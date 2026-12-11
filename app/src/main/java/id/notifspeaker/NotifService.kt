package id.notifspeaker

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import java.util.ArrayDeque
import java.util.Locale

class NotifService : NotificationListenerService(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pendingSpeech = ArrayDeque<String>()

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        // Bila listener baru tersambung sesudah transaksi masuk, ambil
        // notifikasi merchant aktif yang masih sangat baru. Dedupe persisten
        // mencegah notifikasi lama diucapkan ulang.
        scanActiveMerchantNotifications(maxAgeMs = 120_000)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.setLanguage(Locale("id", "ID"))
            ready = true
            while (pendingSpeech.isNotEmpty()) {
                speakNow(pendingSpeech.removeFirst())
            }
        } else {
            saveStatus("TTS gagal dimulai (status $status)")
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!isConfiguredMerchant(sbn.packageName)) return

        if (isGroupSummary(sbn.notification)) {
            // Merchant BCA mengirim ringkasan grup tanpa teks sesudah
            // notifikasi transaksi. Ringkasan itu tidak boleh menimpa
            // kandidat/status, tetapi menjadi pemicu untuk memeriksa
            // notifikasi anak aktif bila anaknya terlewat.
            scanActiveMerchantNotifications(maxAgeMs = 120_000)
            return
        }

        val full = notificationText(sbn.notification)
        if (full.isEmpty()) {
            scanActiveMerchantNotifications(maxAgeMs = 120_000)
            return
        }

        processMerchantNotification(sbn, full)
    }

    private fun scanActiveMerchantNotifications(maxAgeMs: Long) {
        val now = System.currentTimeMillis()
        val candidates = try {
            activeNotifications?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }

        candidates
            .asSequence()
            .filter { isConfiguredMerchant(it.packageName) }
            .filter { !isGroupSummary(it.notification) }
            .filter { now - it.postTime in 0..maxAgeMs }
            .map { it to notificationText(it.notification) }
            .filter { (_, text) -> text.isNotEmpty() && parseAmount(text) != null }
            .sortedBy { (sbn, _) -> sbn.postTime }
            .forEach { (sbn, text) -> processMerchantNotification(sbn, text) }
    }

    private fun processMerchantNotification(sbn: StatusBarNotification, full: String) {
        val p = Prefs.get(this)
        saveCandidate(sbn.packageName, full)

        val amount = parseAmount(full)
        if (amount == null) {
            saveStatus("Ditolak: nominal tidak ditemukan pada notifikasi merchant")
            return
        }

        val keys = (p.getString("keyword", "") ?: "")
            .split(",")
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        if (keys.isNotEmpty() && keys.none { full.lowercase().contains(it) }) {
            saveStatus("Ditolak: kata kunci tidak ditemukan")
            return
        }

        val notificationKey = listOf(
            sbn.packageName,
            sbn.id.toString(),
            sbn.tag.orEmpty(),
            sbn.postTime.toString(),
            amount.toString()
        ).joinToString("|")
        if (p.getString("lastNotificationKey", "") == notificationKey) return

        // Merchant BCA dapat mengirim dua notifikasi anak identik untuk satu
        // transaksi. Dedupe disimpan persisten agar tetap bekerja bila
        // proses aplikasi dimulai ulang di antara kedua notifikasi.
        val now = System.currentTimeMillis()
        val lastAmountKey = sbn.packageName + "|" + amount + "|" + full
        val lastAmountAt = p.getLong("lastAmountAt", 0L)
        if (p.getString("lastAmountKey", "") == lastAmountKey && now - lastAmountAt < 15_000) {
            p.edit().putString("lastNotificationKey", notificationKey).apply()
            saveStatus("Duplikat transaksi yang sama, tidak diucapkan lagi")
            return
        }

        p.edit()
            .putString("lastNotificationKey", notificationKey)
            .putString("lastAmountKey", lastAmountKey)
            .putLong("lastAmountAt", now)
            .apply()

        val prefix = p.getString("prefix", "Pembayaran diterima") ?: ""
        val suffix = p.getString("suffix", "Matur nuwun kak") ?: ""
        val say = "$prefix $amount rupiah. $suffix".trim()

        if (ready) {
            speakNow(say)
            saveStatus("Diucapkan: $say")
        } else {
            pendingSpeech.addLast(say)
            saveStatus("TTS belum siap, ucapan diantrekan: $say")
        }
    }

    private fun isConfiguredMerchant(pkg: String): Boolean {
        if (pkg == packageName) return false
        val raw = Prefs.get(this).getString("pkg", "com.bca.msb")
        val pkgs = (raw ?: "")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return pkg in pkgs
    }

    private fun isGroupSummary(notification: Notification): Boolean =
        notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

    private fun notificationText(notification: Notification): String {
        val parts = linkedSetOf<String>()

        fun add(value: CharSequence?) {
            val text = value?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) parts.add(text)
        }

        add(notification.tickerText)
        val extras = notification.extras
        listOf(
            Notification.EXTRA_TITLE,
            Notification.EXTRA_TITLE_BIG,
            Notification.EXTRA_TEXT,
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_SUB_TEXT,
            Notification.EXTRA_SUMMARY_TEXT,
            Notification.EXTRA_INFO_TEXT
        ).forEach { key -> add(extras.getCharSequence(key)) }

        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it) }

        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        messages?.forEach { parcelable ->
            if (parcelable is Bundle) {
                add(parcelable.getCharSequence("text"))
            }
        }

        return parts.joinToString(" ").trim()
    }

    private fun saveCandidate(pkg: String, text: String) {
        Prefs.get(this).edit()
            .putString("lastPkg", pkg)
            .putString("lastText", text)
            .apply()
    }

    private fun saveStatus(status: String) {
        Prefs.get(this).edit().putString("lastStatus", status).apply()
    }

    private fun speakNow(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "n${System.currentTimeMillis()}")
    }

    private fun parseAmount(s: String): Long? {
        val explicit = Regex(
            """(?:Rp\.?|IDR)\s*([0-9][0-9.,]*)\s*(ribu|rb|juta|jt)?""",
            RegexOption.IGNORE_CASE
        ).find(s)
        if (explicit != null) {
            return amountValue(explicit.groupValues[1], explicit.groupValues[2])
        }

        val lower = s.lowercase()
        val paymentLike = listOf(
            "pembayaran", "transaksi", "berhasil", "diterima", "masuk", "qris", "nominal", "sebesar"
        ).any { lower.contains(it) }
        if (!paymentLike) return null

        val grouped = Regex("""(?<![0-9.,])([0-9]{1,3}(?:[.,][0-9]{3})+)(?![0-9.,])""")
            .find(s)
        if (grouped != null) return amountValue(grouped.groupValues[1], "")

        val labelled = Regex(
            """(?:sebesar|nominal|total|jumlah)\D{0,20}([0-9]{4,9})(?![0-9])""",
            RegexOption.IGNORE_CASE
        ).find(s)
        if (labelled != null) return amountValue(labelled.groupValues[1], "")

        return null
    }

    private fun amountValue(raw: String, multiplier: String): Long? {
        var number = raw.trimEnd('.', ',')
        number = number.replace(Regex("""[.,][0-9]{1,2}$"""), "")
        val base = number.filter { it.isDigit() }.toLongOrNull() ?: return null
        val factor = when (multiplier.lowercase()) {
            "ribu", "rb" -> 1_000L
            "juta", "jt" -> 1_000_000L
            else -> 1L
        }
        return base * factor
    }
}

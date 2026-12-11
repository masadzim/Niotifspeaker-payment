package id.notifspeaker

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import java.util.Locale

class NotifService : NotificationListenerService(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pendingSpeech = java.util.ArrayDeque<String>()

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            saveStatus("TTS gagal dimulai (status $status)")
            return
        }
        val r = tts?.setLanguage(Locale("id", "ID"))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            // suara Indonesia belum terpasang -> tetap bersuara pakai bahasa default
            tts?.setLanguage(Locale.getDefault())
            saveStatus("Suara bahasa Indonesia belum terpasang, memakai bahasa default")
        }
        ready = true
        while (pendingSpeech.isNotEmpty()) speakNow(pendingSpeech.removeFirst())
    }

    override fun onDestroy() {
        connected = false
        instance = null
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onListenerDisconnected() {
        connected = false
        instance = null
        super.onListenerDisconnected()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
        instance = this
        // ambil notifikasi merchant yang sempat masuk sebelum listener tersambung
        try { scanActiveMerchantNotifications(120_000L) } catch (e: Exception) { }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        try {
            val pkg = sbn.packageName
            if (pkg == packageName) return
            val n = sbn.notification

            // penghitung: bukti listener benar-benar menerima notifikasi (dari aplikasi apa pun)
            val sp = Prefs.get(this)
            sp.edit()
                .putInt("seenCount", sp.getInt("seenCount", 0) + 1)
                .putString("seenLast", pkg + " @ " +
                    java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(java.util.Date()))
                .apply()

            if (!isConfiguredMerchant(pkg)) {
                // simpan kandidat (lokal saja) supaya paket mudah dipilih di layar utama
                val t = notificationText(n)
                if (t.isNotEmpty() && CANDIDATE_RE.containsMatchIn(t)) saveCandidate(pkg, t)
                return
            }
            if (isGroupSummary(n)) { scanActiveMerchantNotifications(120_000L); return }
            val text = notificationText(n)
            if (text.isEmpty()) { scanActiveMerchantNotifications(120_000L); return }
            processMerchantNotification(sbn, text)
        } catch (e: Exception) {
            saveStatus("Error: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- proses

    private fun processMerchantNotification(sbn: StatusBarNotification, text: String) {
        val p = Prefs.get(this)
        saveCandidate(sbn.packageName, text)

        val amount = parseAmount(text)
        if (amount == null) {
            saveStatus("Ditolak: nominal tidak ditemukan pada notifikasi merchant")
            return
        }

        val keys = (p.getString("keyword", "") ?: "")
            .split(",").map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        if (keys.isNotEmpty()) {
            val low = text.lowercase(Locale.ROOT)
            if (keys.none { low.contains(it) }) {
                saveStatus("Ditolak: kata kunci tidak ditemukan")
                return
            }
        }

        val notifKey = listOf(
            sbn.packageName, sbn.id.toString(), sbn.tag ?: "", sbn.postTime.toString(), amount.toString()
        ).joinToString("|")
        // daftar notifikasi yang sudah diproses (penting untuk notifikasi GROUP:
        // saat ringkasan group diperbarui, anak lama tidak boleh dibacakan lagi)
        val seenKeys = (p.getString("spokenKeys", "") ?: "").split("\n").filter { it.isNotEmpty() }
        if (notifKey in seenKeys) return
        val newSeen = (seenKeys + notifKey).takeLast(40).joinToString("\n")

        val now = System.currentTimeMillis()
        val amountKey = sbn.packageName + "|" + amount + "|" + text
        val lastAt = p.getLong("lastAmountAt", 0L)
        if (p.getString("lastAmountKey", "") == amountKey && now - lastAt < 15_000L) {
            p.edit().putString("spokenKeys", newSeen).apply()
            saveStatus("Duplikat transaksi yang sama, tidak diucapkan lagi")
            return
        }
        p.edit()
            .putString("spokenKeys", newSeen)
            .putString("lastAmountKey", amountKey)
            .putLong("lastAmountAt", now)
            .apply()

        val prefix = p.getString("prefix", "Pembayaran diterima") ?: ""
        val suffix = p.getString("suffix", "Matur nuwun kak") ?: ""
        val say = "$prefix $amount rupiah. $suffix".trim()
        if (!ready) {
            pendingSpeech.addLast(say)
            saveStatus("TTS belum siap, ucapan diantrekan: $say")
        } else {
            speakNow(say)
            saveStatus("Diucapkan: $say")
        }
    }

    private fun scanActiveMerchantNotifications(maxAgeMs: Long) {
        val now = System.currentTimeMillis()
        val active: List<StatusBarNotification> =
            try { activeNotifications?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }
        active
            .filter { isConfiguredMerchant(it.packageName) }
            .filter { !isGroupSummary(it.notification) }
            .filter { now - it.postTime <= maxAgeMs }
            .map { it to notificationText(it.notification) }
            .filter { it.second.isNotEmpty() }
            .sortedBy { it.first.postTime }
            .forEach { processMerchantNotification(it.first, it.second) }
    }

    /**
     * Dipakai tombol "Tes suara": ambil nominal dari notifikasi merchant yang SUDAH ADA
     * (termasuk yang tampil di dalam group). Kalau tidak ada, pakai [fallback].
     */
    fun testFromExisting(fallback: Long): String {
        val active: List<StatusBarNotification> =
            try { activeNotifications?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }
        var foundAmount: Long? = null
        for (sbn in active.filter { isConfiguredMerchant(it.packageName) && !isGroupSummary(it.notification) }
            .sortedByDescending { it.postTime }) {
            val a = parseAmount(notificationText(sbn.notification))
            if (a != null) { foundAmount = a; break }
        }
        val amount = foundAmount ?: fallback
        val p = Prefs.get(this)
        val prefix = p.getString("prefix", "Pembayaran diterima") ?: ""
        val suffix = p.getString("suffix", "Matur nuwun kak") ?: ""
        val say = "$prefix $amount rupiah. $suffix".trim()
        if (ready) speakNow(say) else pendingSpeech.addLast(say)
        return if (foundAmount != null) "Diambil dari notifikasi Merchant BCA yang ada: Rp $amount"
        else "Tidak ada notifikasi merchant aktif, memakai nominal cadangan: Rp $amount"
    }

    private fun speakNow(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "n" + System.currentTimeMillis())
    }

    // ---------------------------------------------------------------- util

    private fun configuredPackages(): List<String> {
        val raw = Prefs.get(this).getString("pkg", Prefs.DEFAULT_PKG) ?: ""
        val list = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return if (list.isEmpty()) listOf(Prefs.DEFAULT_PKG) else list
    }

    private fun isConfiguredMerchant(pkg: String): Boolean =
        pkg != packageName && pkg in configuredPackages()

    private fun isGroupSummary(n: Notification): Boolean =
        (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0

    @Suppress("DEPRECATION")
    private fun notificationText(n: Notification): String {
        val parts = LinkedHashSet<String>()
        fun add(cs: CharSequence?) {
            val s = cs?.toString()?.trim() ?: ""
            if (s.isNotEmpty()) parts.add(s)
        }
        add(n.tickerText)
        val ex = n.extras
        for (k in listOf(
            "android.title", "android.title.big", "android.text", "android.bigText",
            "android.subText", "android.summaryText", "android.infoText"
        )) add(ex.getCharSequence(k))
        ex.getCharSequenceArray("android.textLines")?.forEach { add(it) }
        ex.getParcelableArray("android.messages")?.forEach {
            if (it is Bundle) add(it.getCharSequence("text"))
        }
        return parts.joinToString(" ").trim()
    }

    private fun saveCandidate(pkg: String, text: String) {
        Prefs.get(this).edit().putString("lastPkg", pkg).putString("lastText", text).apply()
    }

    private fun saveStatus(s: String) {
        Prefs.get(this).edit().putString("lastStatus", s).apply()
    }

    private fun parseAmount(s: String): Long? {
        val m = AMOUNT_RE.find(s)
        if (m != null) return amountValue(m.groupValues[1], m.groupValues[2])

        val low = s.lowercase(Locale.ROOT)
        if (PAY_WORDS.none { low.contains(it) }) return null

        val m2 = THOUSANDS_RE.find(s)
        if (m2 != null) return amountValue(m2.groupValues[1], "")
        val m3 = LABELED_RE.find(s) ?: return null
        return amountValue(m3.groupValues[1], "")
    }

    private fun amountValue(raw: String, unit: String): Long? {
        val noDecimal = raw.trimEnd('.', ',').replace(DECIMAL_RE, "")
        val n = noDecimal.filter { it.isDigit() }.toLongOrNull() ?: return null
        val mult = when (unit.lowercase(Locale.ROOT)) {
            "jt", "juta" -> 1_000_000L
            "rb", "ribu" -> 1_000L
            else -> 1L
        }
        return n * mult
    }

    companion object {
        /** true bila sistem Android sedang menyambungkan listener ini */
        @Volatile var connected = false
        @Volatile var instance: NotifService? = null

        private val AMOUNT_RE =
            Regex("""(?:Rp\.?|IDR)\s*([0-9][0-9.,]*)\s*(ribu|rb|juta|jt)?""", RegexOption.IGNORE_CASE)
        private val CANDIDATE_RE = Regex("""(?:Rp\.?|IDR)\s*[0-9]""", RegexOption.IGNORE_CASE)
        private val THOUSANDS_RE = Regex("""(?<![0-9.,])([0-9]{1,3}(?:[.,][0-9]{3})+)(?![0-9.,])""")
        private val LABELED_RE =
            Regex("""(?:sebesar|nominal|total|jumlah)\D{0,20}([0-9]{4,9})(?![0-9])""", RegexOption.IGNORE_CASE)
        private val DECIMAL_RE = Regex("""[.,][0-9]{1,2}$""")
        private val PAY_WORDS = listOf(
            "pembayaran", "transaksi", "berhasil", "diterima", "masuk", "qris", "nominal", "sebesar"
        )
    }
}

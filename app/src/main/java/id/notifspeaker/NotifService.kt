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
    private val recent = HashMap<String, Long>()
    private val pendingSpeech = ArrayDeque<String>()

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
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
        if (sbn.packageName == packageName) return

        val p = Prefs.get(this)
        val pkgs = configuredPackages(p.getString("pkg", "com.bca.msb"))
        if (pkgs.isEmpty() || sbn.packageName !in pkgs) return

        val full = notificationText(sbn.notification)
        if (full.isEmpty()) {
            saveCandidate(sbn.packageName, "(notifikasi tanpa teks)")
            saveStatus("Ditolak: notifikasi merchant tidak membawa teks")
            return
        }

        // Kandidat hanya berasal dari paket merchant yang dipilih. Promo atau
        // notifikasi aplikasi lain tidak lagi menimpanya.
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

        val now = System.currentTimeMillis()
        val dedupeKey = sbn.packageName + "|" + amount
        recent.entries.removeIf { now - it.value > 15_000 }
        if (recent.containsKey(dedupeKey)) {
            saveStatus("Duplikat nominal sama dalam 15 detik, tidak diucapkan lagi")
            return
        }
        recent[dedupeKey] = now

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

    private fun configuredPackages(raw: String?): List<String> =
        (raw ?: "")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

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

        // Format tanpa awalan mata uang, misalnya "sebesar 15.000" atau
        // "nominal 15000". Angka berkelompok ribuan didahulukan.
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

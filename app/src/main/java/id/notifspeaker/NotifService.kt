package id.notifspeaker

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import java.util.Locale

class NotifService : NotificationListenerService(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val recent = HashMap<String, Long>()

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.setLanguage(Locale("id", "ID"))
            ready = true
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val ex = sbn.notification.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        val full = "$title $text".trim()
        if (full.isEmpty()) return

        val amount = parseAmount(full) ?: return

        val p = Prefs.get(this)
        // Hanya simpan kandidat pembayaran berisi nominal Rp. Notifikasi lain
        // tidak boleh menimpa paket merchant yang sedang dicari pengguna.
        p.edit().putString("lastPkg", sbn.packageName).putString("lastText", full).apply()

        val pkgs = (p.getString("pkg", "") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (pkgs.isEmpty() || sbn.packageName !in pkgs) return

        val keys = (p.getString("keyword", "") ?: "").split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (keys.isNotEmpty() && keys.none { full.lowercase().contains(it) }) return

        val now = System.currentTimeMillis()
        val k = sbn.packageName + "|" + full
        recent.entries.removeIf { now - it.value > 15000 }
        if (recent.containsKey(k)) return
        recent[k] = now

        val prefix = p.getString("prefix", "Pembayaran diterima") ?: ""
        val suffix = p.getString("suffix", "Matur nuwun kak") ?: ""
        val say = "$prefix $amount rupiah. $suffix".trim()
        if (ready) tts?.speak(say, TextToSpeech.QUEUE_ADD, null, "n$now")
    }

    private fun parseAmount(s: String): Long? {
        val m = Regex("""Rp\.?\s*([0-9][0-9.,]*)""", RegexOption.IGNORE_CASE).find(s) ?: return null
        var n = m.groupValues[1].trimEnd('.', ',')
        n = n.replace(Regex("""[.,]\d{1,2}$"""), "")
        return n.filter { it.isDigit() }.toLongOrNull()
    }
}

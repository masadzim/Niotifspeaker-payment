package id.notifspeaker

import android.app.Notification
import android.content.Context
import android.content.pm.ApplicationInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import java.util.Locale

class NotifService : NotificationListenerService(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pendingSpeech = java.util.ArrayDeque<String>()

    /**
     * Cache context paket pengirim, dipakai saat membaca custom RemoteViews.
     * Dibuat sekali per paket karena createPackageContext relatif mahal.
     */
    private val remoteViewsContexts = HashMap<String, Context>()

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            saveStatus("TTS gagal dimulai (status $status)")
            return
        }
        // suara mengikuti volume ALARM (bukan media/notifikasi)
        tts?.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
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
        // Jeda anti-duplikat bisa diatur pengguna (0 = tanpa jeda).
        val dedupeMs = p.getInt("dedupeSeconds", 15).coerceIn(0, 300) * 1000L
        if (dedupeMs > 0 && p.getString("lastAmountKey", "") == amountKey && now - lastAt < dedupeMs) {
            p.edit().putString("spokenKeys", newSeen).apply()
            addHistory(amount, sbn.packageName, "duplikat", text)
            saveStatus("Duplikat transaksi yang sama (jeda ${dedupeMs / 1000} dtk), tidak diucapkan")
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
            addHistory(amount, sbn.packageName, "diantrekan", text)
            saveStatus("TTS belum siap, ucapan diantrekan: $say")
        } else {
            speakNow(say)
            addHistory(amount, sbn.packageName, "diucapkan", text)
            saveStatus("Diucapkan: $say")
        }
    }

    /**
     * Simpan riwayat transaksi terakhir (maksimal 30) di SharedPreferences.
     * Format per baris: waktu\tamount\tpaket\tstatus\tteks
     */
    private fun addHistory(amount: Long, pkg: String, status: String, text: String) {
        val p = Prefs.get(this)
        val flat = text.replace('\n', ' ').replace('\t', ' ').trim()
        val record = listOf(
            System.currentTimeMillis().toString(),
            amount.toString(),
            pkg,
            status,
            flat
        ).joinToString("\t")
        val old = (p.getString("history", "") ?: "")
            .split("\n").filter { it.isNotEmpty() }
        p.edit().putString("history", (listOf(record) + old).take(30).joinToString("\n")).apply()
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
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
        }
        tts?.speak(text, TextToSpeech.QUEUE_ADD, params, "n" + System.currentTimeMillis())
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
        val fromExtras = parts.joinToString(" ").trim()
        if (fromExtras.isNotEmpty()) return fromExtras

        // Beberapa merchant (mis. BCA Merchant / com.bca.msb) mengosongkan extras
        // dan menaruh seluruh teks di custom RemoteViews. Baca isinya sebagai fallback.
        return remoteViewsText(n)
    }

    /**
     * Ekstrak teks dari Notification.contentView / bigContentView.
     * Layout di-inflate memakai context milik paket pengirim supaya resource-nya benar.
     */
    @Suppress("DEPRECATION")
    private fun remoteViewsText(n: Notification): String {
        val rv: RemoteViews =
            n.bigContentView ?: n.contentView ?: n.headsUpContentView ?: return ""
        val srcPkg = (n.extras?.getParcelable("android.appInfo") as? ApplicationInfo)?.packageName
            ?: return ""
        if (srcPkg == packageName) return ""

        return try {
            val src = packageContext(srcPkg)
            val root = rv.apply(src, FrameLayout(src))
            val out = StringBuilder()
            collectText(root, out)
            out.toString().trim()
        } catch (t: Throwable) {
            Log.w(TAG, "RemoteViews gagal dibaca: $srcPkg", t)
            ""
        }
    }

    private fun packageContext(pkg: String): Context {
        remoteViewsContexts[pkg]?.let { return it }
        val ctx = createPackageContext(
            pkg,
            Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY
        )
        remoteViewsContexts[pkg] = ctx
        return ctx
    }

    private fun collectText(v: View, out: StringBuilder) {
        if (v is TextView) {
            val s = v.text?.toString()?.trim() ?: ""
            if (s.isNotEmpty()) {
                if (out.isNotEmpty()) out.append('\n')
                out.append(s)
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) collectText(v.getChildAt(i), out)
        }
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
        private const val TAG = "NotifSpeaker"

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

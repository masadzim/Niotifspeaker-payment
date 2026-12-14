package id.notifspeaker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

class NotifService : NotificationListenerService(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val pendingSpeech = java.util.ArrayDeque<String>()

    /**
     * Cache context paket pengirim, dipakai saat membaca custom RemoteViews.
     * Dibuat sekali per paket karena createPackageContext relatif mahal.
     */
    private val remoteViewsContexts = HashMap<String, Context>()

    /** Booster volume: jumlah ucapan aktif & volume alarm sebelum dinaikkan. */
    private var speakingCount = 0
    private var boostApplied = false
    private var savedAlarmVolume = -1

    override fun onCreate() {
        super.onCreate()
        ensureBannerChannel()
        postStatusBanner()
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
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) = finishUtterance()

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finishUtterance()
        })
        ready = true
        while (pendingSpeech.isNotEmpty()) speakNow(pendingSpeech.removeFirst())
        postStatusBanner()
    }

    override fun onDestroy() {
        connected = false
        instance = null
        restoreBoost()
        cancelStatusBanner()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onListenerDisconnected() {
        connected = false
        instance = null
        postStatusBanner()
        super.onListenerDisconnected()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
        instance = this
        postStatusBanner()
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
            .split(Regex("[,;\\n]")).map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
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
            saveStatus("Diucapkan (${Prefs.merchantLabel(sbn.packageName)}): $say")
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
        p.edit().putString("history", (listOf(record) + old).take(500).joinToString("\n")).apply()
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

    fun replay(amount: Long) {
        val p = Prefs.get(this)
        val prefix = p.getString("prefix", "Pembayaran diterima") ?: ""
        val suffix = p.getString("suffix", "Matur nuwun kak") ?: ""
        val say = "$prefix $amount rupiah. $suffix".trim()
        if (ready) speakNow(say) else pendingSpeech.addLast(say)
    }

    private fun speakNow(text: String) {
        val engine = tts ?: return
        applyBoost()
        speakingCount++
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
        }
        val res = engine.speak(text, TextToSpeech.QUEUE_ADD, params, "n" + System.currentTimeMillis())
        if (res != TextToSpeech.SUCCESS) finishUtterance()
    }

    // ---------------------------------------------------------------- banner

    /** Dipakai layar utama setelah izin notifikasi diberikan. */
    fun refreshBanner() = postStatusBanner()

    private fun ensureBannerChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            BANNER_CHANNEL,
            "Status aktif",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Banner senyap yang menunjukkan Notif Speaker aktif"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }

    private fun postStatusBanner() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val p = Prefs.get(this)
        val last = p.getString("lastStatus", "") ?: ""
        val text = when {
            !connected -> "Listener terputus — buka aplikasi untuk menyambungkan ulang"
            last.startsWith("Diucapkan") -> last
            else -> "Menunggu pembayaran • siap mengucapkan nominal"
        }
        val tap = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, BANNER_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_speaker)
            .setContentTitle(if (connected) "Notif Speaker aktif" else "Notif Speaker terputus")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setSound(null, null)
            .setDefaults(0)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(tap)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(BANNER_ID, n)
    }

    private fun cancelStatusBanner() {
        getSystemService(NotificationManager::class.java)?.cancel(BANNER_ID)
    }

    // ---------------------------------------------------------------- booster

    /**
     * Bila booster aktif, naikkan volume stream ALARM ke target sebelum bicara.
     * Volume asli disimpan dan dikembalikan setelah ucapan terakhir selesai.
     */
    private fun applyBoost() {
        val p = Prefs.get(this)
        if (!p.getBoolean("boostEnabled", false)) return
        try {
            val am = getSystemService(AudioManager::class.java) ?: return
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val pct = p.getInt("boostPercent", 100).coerceIn(50, 100)
            val target = (max * pct / 100f).roundToInt().coerceIn(1, max)
            if (savedAlarmVolume < 0) savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) != target) {
                am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
                boostApplied = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Booster volume tidak diizinkan sistem", e)
            savedAlarmVolume = -1
        }
    }

    private fun finishUtterance() {
        if (speakingCount > 0) speakingCount--
        if (speakingCount == 0) restoreBoost()
    }

    private fun restoreBoost() {
        if (!boostApplied) {
            savedAlarmVolume = -1
            return
        }
        try {
            val am = getSystemService(AudioManager::class.java)
            if (am != null && savedAlarmVolume >= 0) {
                am.setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal mengembalikan volume alarm", e)
        }
        boostApplied = false
        savedAlarmVolume = -1
    }

    // ---------------------------------------------------------------- util

    private fun configuredPackages(): List<String> {
        val raw = Prefs.get(this).getString("pkg", Prefs.DEFAULT_PKG) ?: ""
        val list = raw.split(Regex("[,;\\n]")).map { it.trim() }.filter { it.isNotEmpty() }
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
        postStatusBanner()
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
        private const val BANNER_ID = 1001
        private const val BANNER_CHANNEL = "status_aktif"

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

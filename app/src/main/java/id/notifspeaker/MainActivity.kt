package id.notifspeaker

import android.Manifest
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.PowerManager
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale

/**
 * Layar utama Notif Speaker.
 * UI dibangun sepenuhnya dari kode (tanpa resource XML) supaya APK tetap kecil.
 */
class MainActivity : Activity() {

    // ------------------------------------------------------------------ warna
    private val cBg = 0xFFF3F5F9.toInt()
    private val cInk = 0xFF0F172A.toInt()
    private val cMuted = 0xFF64748B.toInt()
    private val cFaint = 0xFF94A3B8.toInt()
    private val cAccent = 0xFF2563EB.toInt()
    private val cField = 0xFFF1F5F9.toInt()
    private val cLine = 0xFFE7ECF3.toInt()
    private val cGreen = 0xFF16A34A.toInt()
    private val cAmber = 0xFFD97706.toInt()
    private val cRed = 0xFFDC2626.toInt()

    // ------------------------------------------------------------------ view
    private lateinit var etKey: EditText
    private lateinit var etPrefix: EditText
    private lateinit var etSuffix: EditText
    private lateinit var etNominal: EditText
    private lateinit var etManualPkg: EditText
    private lateinit var tvStatus: TextView
    private lateinit var tvSeen: TextView
    private lateinit var tvLast: TextView
    private lateinit var tvBanner: TextView
    private lateinit var tvDedupe: TextView
    private lateinit var pillAccess: TextView
    private lateinit var pillListener: TextView
    private lateinit var btnSave: TextView
    private lateinit var btnEdit: TextView
    private lateinit var historyBox: LinearLayout
    private lateinit var healthBox: LinearLayout
    private lateinit var recapBox: LinearLayout
    private lateinit var profileChips: LinearLayout
    private lateinit var tvEditorTitle: TextView
    private lateinit var btnProfileEnabled: TextView
    private lateinit var btnAddMerchant: TextView
    private lateinit var btnRemoveMerchant: TextView
    private lateinit var btnAddManual: TextView
    private lateinit var tvShiftTitle: TextView
    private lateinit var tvShiftAmount: TextView
    private lateinit var tvShiftDetail: TextView
    private lateinit var btnShift: TextView
    private lateinit var btnShareShift: TextView

    /** Draf profil merchant selama layar terbuka; baru ditulis saat Simpan. */
    private val draftProfiles = ArrayList<Prefs.Profile>()
    private var selectedPkg: String? = null

    private var seekDedupe: SeekBar? = null
    private val dedupeChips = ArrayList<Pair<Int, TextView>>()
    private var pendingDedupe = 15
    private var editing = false

    private lateinit var switchBoost: TextView
    private lateinit var tvBoostLevel: TextView
    private var seekBoost: SeekBar? = null
    private var pendingBoost = false
    private var pendingBoostPct = 100

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsLangOk = true

    private val handler = Handler(Looper.getMainLooper())
    private var lastHistoryRaw: String? = null
    private val ticker = object : Runnable {
        override fun run() {
            refreshStatus()
            maybeRenderHistory()
            handler.postDelayed(this, 2000)
        }
    }

    // ------------------------------------------------------------------ siklus
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = 0xFF0B1F3A.toInt()
        window.navigationBarColor = cBg
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = 0 // ikon status bar terang di atas header gelap

        val p = Prefs.get(this)
        draftProfiles.addAll(Prefs.profiles(this))
        pendingBoost = p.getBoolean("boostEnabled", false)
        pendingBoostPct = p.getInt("boostPercent", 100).coerceIn(50, 100)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
        }

        root.addView(buildHeader())

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(MATCH, 0).apply { weight = 1f }
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }
        scroll.addView(col)

        col.addView(buildStatusCard())
        col.addView(buildHealthCard())
        col.addView(buildRecapCard())
        col.addView(buildSourceCard())
        col.addView(buildDedupeCard(p))
        col.addView(buildBoosterCard())
        col.addView(buildTestCard(p))
        col.addView(buildPermissionCard())
        col.addView(buildHistoryCard())

        root.addView(scroll)
        root.addView(buildSaveBar())

        setContentView(root)

        pendingDedupe = p.getInt("dedupeSeconds", 15).coerceIn(0, 60)
        setDedupe(pendingDedupe)
        selectProfile(draftProfiles.firstOrNull()?.pkg ?: Prefs.DEFAULT_PKG)
        setEditing(false)
        maybeRequestNotificationPermission()

        tts = TextToSpeech(this) { s ->
            if (s == TextToSpeech.SUCCESS) {
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                val r = tts?.setLanguage(Locale("id", "ID"))
                ttsLangOk = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                ttsReady = true
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        maybeRenderHistory(force = true)
        handler.postDelayed(ticker, 2000)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ header
    private fun buildHeader(): View {
        val h = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B1F3A.toInt(), 0xFF173A7A.toInt(), 0xFF2563EB.toInt())
            )
            setPadding(dp(20), dp(16), dp(20), dp(20))
        }

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(text("NOTIF SPEAKER", 11f, 0xFF9FB6E8.toInt(), bold = true).apply {
            letterSpacing = 0.18f
        }, LinearLayout.LayoutParams(0, WRAP).apply { weight = 1f })
        top.addView(text("v" + versionName(), 11.5f, 0xFF9FB6E8.toInt()))
        h.addView(top)

        h.addView(text("Pembayaran Masuk", 27f, Color.WHITE, bold = true).apply {
            setPadding(0, dp(6), 0, 0)
        })
        h.addView(text("Nominal pembayaran Merchant langsung diucapkan", 12.5f, 0xFFC7D5F5.toInt()).apply {
            setPadding(0, dp(4), 0, 0)
        })

        val pills = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(13), 0, 0)
        }
        pillAccess = pill("Akses notifikasi")
        pillListener = pill("Listener")
        pills.addView(pillAccess, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        pills.addView(pillListener)
        h.addView(pills)
        return h
    }

    private fun pill(label: String): TextView = TextView(this).apply {
        text = "● $label"
        textSize = 11.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = rounded(0x33FFFFFF, 999)
    }

    private fun stylePill(v: TextView, label: String, ok: Boolean) {
        v.text = (if (ok) "● " else "○ ") + label
        v.setTextColor(if (ok) 0xFFBBF7D0.toInt() else 0xFFFDE68A.toInt())
        v.background = rounded(if (ok) 0x3322C55E else 0x33F59E0B, 999)
    }

    // ------------------------------------------------------------------ kartu
    private fun buildStatusCard(): View {
        val c = card("Status terakhir")
        tvStatus = text("Belum ada aktivitas", 15f, cInk, bold = true)
        c.addView(tvStatus, topMargin(10))

        tvSeen = text("", 12f, cMuted).apply { setPadding(0, dp(6), 0, 0) }
        c.addView(tvSeen)

        c.addView(text("Notifikasi merchant terakhir", 11.5f, cFaint, bold = true).apply {
            setPadding(0, dp(12), 0, 0)
        })
        tvLast = text("", 12.5f, cMuted).apply {
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(4), 0, 0)
        }
        c.addView(tvLast)

        tvBanner = text("", 12f, cAccent, bold = true).apply {
            setPadding(0, dp(12), 0, 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { onBannerClick() }
        }
        c.addView(tvBanner)
        return c
    }


    private fun buildHealthCard(): View {
        val c = card("Kesehatan & keandalan")
        healthBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(healthBox, topMargin(4))
        c.addView(hintText("Ketuk baris bermasalah untuk membuka pengaturan terkait. Pemeriksaan diperbarui otomatis."))
        return c
    }

    private fun buildRecapCard(): View {
        val c = card("Rekap transaksi")

        tvShiftTitle = text("", 11.5f, cFaint, bold = true).apply {
            letterSpacing = 0.06f
            setPadding(0, dp(12), 0, 0)
        }
        c.addView(tvShiftTitle)
        tvShiftAmount = text("Rp 0  •  0 trx", 23f, cInk, bold = true).apply {
            setPadding(0, dp(3), 0, 0)
        }
        c.addView(tvShiftAmount)
        tvShiftDetail = text("", 12f, cMuted).apply { setPadding(0, dp(3), 0, 0) }
        c.addView(tvShiftDetail)

        btnShift = actionButton("Mulai shift", primary = true) { toggleShift() }
        c.addView(btnShift)

        recapBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(recapBox, topMargin(4))

        btnShareShift = actionButton("Bagikan CSV shift", primary = false) { shareRecapCsv(shiftOnly = true) }
        c.addView(btnShareShift)
        c.addView(actionButton("Bagikan CSV semua riwayat", primary = false) { shareRecapCsv(shiftOnly = false) })
        c.addView(hintText("Shift dihitung sejak tombol Mulai shift ditekan. Duplikat tidak dihitung. Riwayat tersimpan hingga 500 transaksi."))
        return c
    }

    private fun healthRow(ok: Boolean, label: String, detail: String, intent: Intent? = null): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            if (intent != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { open(intent) }
            }
        }
        row.addView(text(if (ok) "●" else "○", 16f, if (ok) cGreen else cRed, bold = true),
            LinearLayout.LayoutParams(dp(24), WRAP))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(label, 13.5f, cInk, bold = true))
        col.addView(text(detail, 11.5f, cMuted).apply { setPadding(0, dp(2), 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, WRAP).apply { weight = 1f })
        if (intent != null) row.addView(text("›", 20f, cFaint))
        return row
    }

    private fun renderHealth() {
        if (!::healthBox.isInitialized) return
        healthBox.removeAllViews()
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryOk = pm?.isIgnoringBatteryOptimizations(packageName) == true
        val bannerOk = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val audio = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val alarmVol = audio?.getStreamVolume(AudioManager.STREAM_ALARM) ?: 0
        val alarmMax = audio?.getStreamMaxVolume(AudioManager.STREAM_ALARM) ?: 0
        val boost = Prefs.get(this).getBoolean("boostEnabled", false)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val dndOk = nm == null || nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL ||
            nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        val pkgs = configuredPackages()
        val installed = pkgs.count { pkg ->
            try { packageManager.getPackageInfo(pkg, 0); true } catch (e: Exception) { false }
        }
        healthBox.addView(healthRow(accessEnabled(), "Akses notifikasi",
            if (accessEnabled()) "Aktif" else "Belum aktif — ketuk untuk mengaktifkan",
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)))
        healthBox.addView(healthRow(NotifService.connected, "Listener terhubung",
            if (NotifService.connected) "Terhubung ke sistem" else "Belum terhubung — matikan lalu hidupkan akses notifikasi",
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)))
        healthBox.addView(healthRow(batteryOk, "Optimasi baterai",
            if (batteryOk) "Tidak dibatasi" else "Masih dibatasi — aplikasi bisa dimatikan sistem",
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)))
        healthBox.addView(healthRow(bannerOk, "Banner status",
            if (bannerOk) "Izin notifikasi aktif" else "Izin notifikasi belum diberikan",
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)))
        healthBox.addView(healthRow(alarmVol > 0 || boost, "Volume alarm",
            when {
                alarmVol > 0 -> "$alarmVol dari $alarmMax"
                boost -> "0, tetapi booster volume aktif"
                else -> "0 dan booster mati — suara tidak akan terdengar"
            }, Intent(Settings.ACTION_SOUND_SETTINGS)))
        healthBox.addView(healthRow(dndOk, "Mode Jangan Ganggu",
            if (dndOk) "Tidak menghalangi" else "Aktif — periksa pengecualian alarm/TTS",
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)))
        healthBox.addView(healthRow(ttsReady && ttsLangOk, "Suara bahasa Indonesia",
            when {
                !ttsReady -> "Mesin TTS belum siap"
                !ttsLangOk -> "Bahasa Indonesia belum terpasang"
                else -> "Siap"
            }, Intent("com.android.settings.TTS_SETTINGS")))
        healthBox.addView(healthRow(installed == pkgs.size, "Aplikasi merchant",
            "$installed dari ${pkgs.size} paket terpasang: " + pkgs.joinToString(", ") { Prefs.label(this, it) }))
    }

    private fun configuredPackages(): List<String> {
        if (draftProfiles.isNotEmpty()) return draftProfiles.map { it.pkg }
        return Prefs.profiles(this).map { it.pkg }
    }

    private data class Tx(val ts: Long, val amount: Long, val pkg: String, val status: String, val detail: String)

    private fun transactions(raw: String): List<Tx> = raw.split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
        val f = line.split("\t")
        if (f.size < 5) null else Tx(f[0].toLongOrNull() ?: 0L, f[1].toLongOrNull() ?: 0L, f[2], f[3], f[4])
    }

    private fun renderRecap(raw: String) {
        if (!::recapBox.isInitialized) return
        recapBox.removeAllViews()
        val valid = transactions(raw).filter { it.status == "diucapkan" || it.status == "diantrekan" }
        val p = Prefs.get(this)
        val active = p.getBoolean("shiftActive", false)
        val now = System.currentTimeMillis()
        val start = p.getLong("shiftStart", 0L)
        val lastStart = p.getLong("lastShiftStart", 0L)
        val lastEnd = p.getLong("lastShiftEnd", 0L)
        val shift = when {
            active && start > 0 -> valid.filter { it.ts >= start }
            !active && lastStart > 0 && lastEnd > 0 -> valid.filter { it.ts in lastStart..lastEnd }
            else -> emptyList()
        }

        tvShiftTitle.text = when {
            active -> "SHIFT AKTIF • MULAI " + timeOf(start)
            lastStart > 0 && lastEnd > 0 -> "SHIFT TERAKHIR • " + timeOf(lastStart) + "–" + timeOf(lastEnd)
            else -> "BELUM ADA SHIFT"
        }
        tvShiftAmount.text = "Rp " + group(shift.sumOf { it.amount }) + "  •  " + shift.size + " trx"
        tvShiftDetail.text = when {
            active -> "Berjalan " + duration(now - start) + " • tutup shift setelah outlet tutup"
            lastStart > 0 && lastEnd > 0 -> "Durasi " + duration(lastEnd - lastStart) + " • mulai shift baru untuk hari berikutnya"
            else -> "Tekan Mulai shift saat mulai berjualan"
        }
        btnShift.text = if (active) "Tutup shift" else "Mulai shift"
        btnShareShift.isEnabled = shift.isNotEmpty()
        btnShareShift.alpha = if (shift.isNotEmpty()) 1f else 0.45f

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = valid.filter { it.ts >= cal.timeInMillis }
        fun summary(label: String, list: List<Tx>) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            row.addView(text(label, 13.5f, cInk, bold = true),
                LinearLayout.LayoutParams(0, WRAP).apply { weight = 1f })
            row.addView(text("Rp " + group(list.sumOf { it.amount }) + "  •  " + list.size + " trx",
                13.5f, cAccent, bold = true))
            recapBox.addView(row)
        }
        recapBox.addView(fieldLabel("Ringkasan harian"))
        summary("Hari ini", today)
        summary("Semua riwayat", valid)
        val byMerchant = today.groupBy { it.pkg }.entries.sortedByDescending { e -> e.value.sumOf { it.amount } }
        if (byMerchant.isEmpty()) {
            recapBox.addView(text("Belum ada transaksi valid hari ini.", 12.5f, cFaint).apply {
                setPadding(0, dp(6), 0, dp(2))
            })
        } else {
            recapBox.addView(fieldLabel("Per merchant hari ini"))
            for ((pkg, list) in byMerchant) summary(Prefs.label(this, pkg), list)
        }
    }

    private fun toggleShift() {
        val p = Prefs.get(this)
        if (p.getBoolean("shiftActive", false)) {
            val start = p.getLong("shiftStart", 0L)
            val end = System.currentTimeMillis()
            val rows = shiftTransactions(start, end)
            p.edit()
                .putBoolean("shiftActive", false)
                .putLong("lastShiftStart", start)
                .putLong("lastShiftEnd", end)
                .apply()
            toast("Shift ditutup • Rp " + group(rows.sumOf { it.amount }) + " • " + rows.size + " trx")
        } else {
            p.edit()
                .putBoolean("shiftActive", true)
                .putLong("shiftStart", System.currentTimeMillis())
                .apply()
            toast("Shift dimulai")
        }
        renderHistory()
    }

    private fun shiftTransactions(start: Long, end: Long): List<Tx> {
        if (start <= 0L || end <= 0L) return emptyList()
        val raw = Prefs.get(this).getString("history", "") ?: ""
        return transactions(raw).filter {
            (it.status == "diucapkan" || it.status == "diantrekan") && it.ts in start..end
        }
    }

    private fun shareRecapCsv(shiftOnly: Boolean) {
        val p = Prefs.get(this)
        val raw = p.getString("history", "") ?: ""
        val rows: List<Tx>
        val title: String
        if (shiftOnly) {
            val active = p.getBoolean("shiftActive", false)
            val start = if (active) p.getLong("shiftStart", 0L) else p.getLong("lastShiftStart", 0L)
            val end = if (active) System.currentTimeMillis() else p.getLong("lastShiftEnd", 0L)
            rows = shiftTransactions(start, end)
            title = "Rekap shift Notif Speaker"
        } else {
            rows = transactions(raw)
            title = "Rekap semua transaksi Notif Speaker"
        }
        if (rows.isEmpty()) { toast("Belum ada transaksi pada periode ini"); return }
        fun esc(v: String) = "\"" + v.replace("\"", "\"\"") + "\""
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val csv = buildString {
            appendLine("# " + title)
            appendLine("# Dibuat, " + fmt.format(Date(System.currentTimeMillis())))
            appendLine("# Total, Rp " + group(rows.sumOf { it.amount }) + ", " + rows.size + " transaksi")
            appendLine("waktu,nominal,merchant,paket,status,teks")
            for (tx in rows) {
                appendLine(listOf(fmt.format(Date(tx.ts)), tx.amount.toString(), Prefs.label(this@MainActivity, tx.pkg),
                    tx.pkg, tx.status, tx.detail).joinToString(",") { esc(it) })
            }
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, csv)
        }
        try { startActivity(Intent.createChooser(intent, "Bagikan rekap CSV")) }
        catch (e: Exception) { toast("Tidak ada aplikasi untuk membagikan CSV") }
    }

    private fun duration(ms: Long): String {
        if (ms <= 0L) return "0 mnt"
        val totalMin = ms / 60_000L
        val h = totalMin / 60L
        val m = totalMin % 60L
        return if (h > 0) "$h jam $m mnt" else "$m mnt"
    }

    private fun buildSourceCard(): View {
        val c = card("Merchant & profil")

        profileChips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(profileChips)
        }
        c.addView(chipScroll, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })

        tvEditorTitle = text("", 13f, 0xFF475569.toInt(), bold = true).apply {
            setPadding(0, dp(14), 0, 0)
        }
        c.addView(tvEditorTitle)

        btnProfileEnabled = text("", 12f, cAccent, bold = true).apply {
            setPadding(dp(12), dp(7), dp(12), dp(7))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (!editing) { toast("Tekan Ubah pengaturan dulu"); return@setOnClickListener }
                val pkg = selectedPkg ?: return@setOnClickListener
                commitEditor()
                val i = draftProfiles.indexOfFirst { it.pkg == pkg }
                if (i >= 0) {
                    draftProfiles[i] = draftProfiles[i].copy(enabled = !draftProfiles[i].enabled)
                    renderProfiles()
                }
            }
        }
        c.addView(btnProfileEnabled, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })

        c.addView(fieldLabel("Kata kunci merchant ini (opsional, pisahkan koma)"))
        etKey = input("", "contoh: diterima,masuk,qris")
        c.addView(etKey)

        c.addView(fieldLabel("Kalimat awal"))
        etPrefix = input("", "contoh: Pembayaran diterima")
        c.addView(etPrefix)

        c.addView(fieldLabel("Kalimat penutup (greeting)"))
        etSuffix = input("", "contoh: Matur nuwun kak")
        c.addView(etSuffix)

        c.addView(hintText("Kosongkan kata kunci bila semua notifikasi berisi nominal Rp dari merchant ini boleh dibacakan. Contoh hasil: “Pembayaran diterima 15000 rupiah. Matur nuwun kak”."))

        btnAddMerchant = actionButton("Tambah aplikasi merchant", primary = false) { showMerchantPicker() }
        c.addView(btnAddMerchant)
        btnRemoveMerchant = actionButton("Hapus merchant terpilih", primary = false) {
            val pkg = selectedPkg
            when {
                pkg == null -> toast("Pilih merchant dulu")
                draftProfiles.size <= 1 -> toast("Minimal satu merchant harus tersisa")
                else -> {
                    draftProfiles.removeAll { it.pkg == pkg }
                    selectedPkg = null
                    selectProfile(draftProfiles.first().pkg)
                    toast("Merchant dihapus")
                }
            }
        }
        c.addView(btnRemoveMerchant)

        c.addView(fieldLabel("Tambah paket manual (bila tidak muncul di daftar aplikasi)"))
        val manualRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        etManualPkg = input("", "contoh: com.bca.msb").apply {
            layoutParams = LinearLayout.LayoutParams(0, WRAP).apply { weight = 1f }
        }
        manualRow.addView(etManualPkg)
        btnAddManual = text("Tambah", 13f, cAccent, bold = true).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isClickable = true
            isFocusable = true
            background = ripple(0xFFE7EEFC.toInt(), 12)
            setOnClickListener { addManualPackage() }
        }
        manualRow.addView(btnAddManual, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(8) })
        c.addView(manualRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        return c
    }

    // ------------------------------------------------------------------ profil merchant

    private fun renderProfiles() {
        if (!::profileChips.isInitialized) return
        profileChips.removeAllViews()
        for (prof in draftProfiles) {
            val on = prof.pkg == selectedPkg
            val chip = text(
                (if (prof.enabled) "" else "○ ") + Prefs.label(this, prof.pkg),
                12f, if (on) Color.WHITE else cAccent, bold = true
            ).apply {
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = rounded(if (on) cAccent else 0xFFEFF3FA.toInt(), 999)
                isClickable = true
                isFocusable = true
                alpha = if (prof.enabled) 1f else 0.62f
                setOnClickListener {
                    if (editing) selectProfile(prof.pkg)
                    else toast("Tekan Ubah pengaturan untuk memilih merchant")
                }
            }
            profileChips.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(6) })
        }
        val prof = draftProfiles.firstOrNull { it.pkg == selectedPkg }
        tvEditorTitle.text = if (prof == null) "Pilih merchant untuk mengatur kalimatnya"
        else "Atur: " + Prefs.label(this, prof.pkg)
        val enabled = prof?.enabled == true
        btnProfileEnabled.text = if (enabled) "● Aktif" else "○ Nonaktif"
        btnProfileEnabled.setTextColor(if (enabled) 0xFF15803D.toInt() else 0xFFB45309.toInt())
        btnProfileEnabled.background = rounded(
            if (enabled) 0xFFE7F8EE.toInt() else 0xFFFEF3C7.toInt(), 999
        )
        btnProfileEnabled.visibility = if (prof == null) View.GONE else View.VISIBLE
    }

    private fun selectProfile(pkg: String) {
        if (selectedPkg != pkg) commitEditor()
        val prof = draftProfiles.firstOrNull { it.pkg == pkg } ?: return
        selectedPkg = pkg
        etKey.setText(prof.keyword)
        etPrefix.setText(prof.prefix)
        etSuffix.setText(prof.suffix)
        renderProfiles()
    }

    /** Simpan isi kolom ke profil yang sedang dipilih (belum ditulis ke penyimpanan). */
    private fun commitEditor() {
        val pkg = selectedPkg ?: return
        if (!::etKey.isInitialized) return
        val i = draftProfiles.indexOfFirst { it.pkg == pkg }
        if (i < 0) return
        draftProfiles[i] = draftProfiles[i].copy(
            keyword = etKey.text.toString().trim(),
            prefix = etPrefix.text.toString().trim(),
            suffix = etSuffix.text.toString().trim()
        )
    }

    private fun addManualPackage() {
        if (!editing) { toast("Tekan Ubah pengaturan dulu"); return }
        val pkg = etManualPkg.text.toString().trim()
        if (pkg.isEmpty()) { toast("Isi nama paket dulu"); return }
        if (!pkg.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) {
            toast("Format paket tidak valid, contoh: com.bca.msb")
            return
        }
        if (draftProfiles.any { it.pkg == pkg }) {
            toast("Paket sudah ada")
            selectProfile(pkg)
            return
        }
        commitEditor()
        draftProfiles.add(Prefs.Profile(pkg))
        etManualPkg.setText("")
        selectProfile(pkg)
        toast(if (Prefs.isInstalled(this, pkg)) "Paket ditambahkan" else "Paket ditambahkan (belum terpasang di HP ini)")
    }

    private fun showMerchantPicker() {
        if (!editing) { toast("Tekan Ubah pengaturan dulu"); return }
        val pm = packageManager
        val found = LinkedHashMap<String, String>()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        try {
            for (ri in pm.queryIntentActivities(launcher, 0)) {
                val pkg = ri.activityInfo.packageName
                if (pkg == packageName) continue
                found[pkg] = ri.loadLabel(pm).toString()
            }
        } catch (e: Exception) {
            // abaikan, masih ada daftar paket dikenal di bawah
        }
        for (pkg in KNOWN_MERCHANTS) {
            if (Prefs.isInstalled(this, pkg)) found.putIfAbsent(pkg, Prefs.label(this, pkg))
        }
        val lastPkg = Prefs.get(this).getString("lastPkg", "") ?: ""
        if (lastPkg.isNotEmpty()) found.putIfAbsent(lastPkg, Prefs.label(this, lastPkg))

        if (found.isEmpty()) { toast("Tidak ada aplikasi yang bisa dipilih"); return }
        val items = found.entries.sortedWith(
            compareBy({ merchantRank(it.key, it.value) }, { it.value.lowercase(Locale.ROOT) })
        )
        val adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val e = items[position]
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(10), dp(20), dp(10))
                }
                val icon = ImageView(this@MainActivity)
                try { icon.setImageDrawable(pm.getApplicationIcon(e.key)) } catch (ex: Exception) { }
                row.addView(icon, LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(14) })
                val col = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
                val added = draftProfiles.any { it.pkg == e.key }
                col.addView(text(e.value, 14.5f, cInk, bold = true))
                col.addView(text(
                    e.key + if (added) "  •  sudah ditambahkan" else "",
                    11.5f, if (added) cGreen else cFaint
                ).apply { setPadding(0, dp(2), 0, 0) })
                row.addView(col, LinearLayout.LayoutParams(0, WRAP).apply { weight = 1f })
                return row
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Pilih aplikasi merchant")
            .setAdapter(adapter) { d, which ->
                d.dismiss()
                val e = items[which]
                if (draftProfiles.any { it.pkg == e.key }) {
                    toast("Sudah ada: " + e.value)
                    selectProfile(e.key)
                } else {
                    commitEditor()
                    draftProfiles.add(Prefs.Profile(e.key))
                    selectProfile(e.key)
                    toast("Ditambahkan: " + e.value)
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Urutkan daftar: aplikasi pembayaran dikenal lebih dulu. */
    private fun merchantRank(pkg: String, label: String): Int {
        if (pkg in KNOWN_MERCHANTS) return 0
        val low = label.lowercase(Locale.ROOT)
        return if (PAY_APP_WORDS.any { low.contains(it) }) 1 else 2
    }

    private fun buildDedupeCard(p: android.content.SharedPreferences): View {
        val current = p.getInt("dedupeSeconds", 15).coerceIn(0, 60)
        tvDedupe = text("", 12.5f, cAccent, bold = true)
        val c = card("Jeda anti-duplikat", tvDedupe)

        seekDedupe = SeekBar(this).apply {
            max = 60
            progress = current
            progressTintList = ColorStateList.valueOf(cAccent)
            thumbTintList = ColorStateList.valueOf(cAccent)
            progressBackgroundTintList = ColorStateList.valueOf(0xFFDCE5F5.toInt())
            splitTrack = false
            setPadding(0, dp(10), 0, dp(4))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    pendingDedupe = progress
                    updateDedupeUi(progress)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        c.addView(seekDedupe, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })

        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), dp(4), dp(2))
        }
        dedupeChips.clear()
        for (sec in intArrayOf(0, 5, 10, 15, 30)) {
            val chip = text(if (sec == 0) "Tanpa jeda" else "$sec dtk", 11.5f, cAccent, bold = true).apply {
                maxLines = 1
                isSingleLine = true
                setPadding(dp(10), dp(6), dp(10), dp(6))
                isClickable = true
                isFocusable = true
                background = rounded(0xFFEFF3FA.toInt(), 999)
                setOnClickListener { setDedupe(sec) }
            }
            dedupeChips.add(sec to chip)
            chips.addView(chip, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(6) })
        }
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }
        c.addView(chipScroll, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })

        c.addView(hintText("Transaksi dengan nominal & teks sama dalam rentang ini hanya diucapkan sekali. Geser ke 0 bila setiap notifikasi harus selalu diucapkan."))
        return c
    }

    private fun buildBoosterCard(): View {
        tvBoostLevel = text("", 12.5f, cAccent, bold = true)
        val c = card("Booster volume", tvBoostLevel)

        switchBoost = text("", 13f, cAccent, bold = true).apply {
            setPadding(dp(14), dp(9), dp(14), dp(9))
            isClickable = true
            isFocusable = true
            background = rounded(0xFFEFF3FA.toInt(), 999)
            setOnClickListener {
                pendingBoost = !pendingBoost
                updateBoostUi()
            }
        }
        c.addView(switchBoost, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(10) })

        c.addView(fieldLabel("Kekuatan booster"))
        seekBoost = SeekBar(this).apply {
            max = 50
            progress = (pendingBoostPct - 50).coerceIn(0, 50)
            progressTintList = ColorStateList.valueOf(cAccent)
            thumbTintList = ColorStateList.valueOf(cAccent)
            progressBackgroundTintList = ColorStateList.valueOf(0xFFDCE5F5.toInt())
            splitTrack = false
            setPadding(0, dp(8), 0, 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    pendingBoostPct = 50 + progress
                    updateBoostUi()
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        c.addView(seekBoost, LinearLayout.LayoutParams(MATCH, WRAP))

        c.addView(hintText("Saat transaksi diucapkan, volume alarm dinaikkan ke target ini lalu dikembalikan seperti semula. Berguna bila volume alarm sedang kecil."))
        updateBoostUi()
        return c
    }

    private fun buildTestCard(p: android.content.SharedPreferences): View {
        val c = card("Uji suara")
        c.addView(fieldLabel("Nominal cadangan"))
        etNominal = input(p.getString("testAmount", "15000") ?: "15000", "contoh: 15000", numeric = true)
        c.addView(etNominal)
        c.addView(hintText("Dipakai hanya bila tidak ada notifikasi merchant aktif di bar notifikasi."))

        val btn = actionButton("Uji suara sekarang", primary = false) { testSpeech() }
        c.addView(btn, topMargin(12))
        return c
    }

    private fun buildPermissionCard(): View {
        val c = card("Izin & daya tahan")
        c.addView(actionButton("Aktifkan akses notifikasi", primary = false) {
            open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        c.addView(actionButton("Buka pengaturan aplikasi (bila akses abu-abu)", primary = false) {
            toast("Di layar berikutnya: tombol ⋮ di kanan atas → Izinkan pengaturan terbatas")
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        c.addView(actionButton("Matikan optimasi baterai", primary = false) {
            open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })
        c.addView(hintText("Agar tidak dimatikan ColorOS: aktifkan Autostart dan kunci aplikasi ini di daftar Recent."))
        return c
    }

    private fun buildHistoryCard(): View {
        val reload = text("Muat ulang", 12f, cAccent, bold = true).apply {
            setPadding(dp(8), dp(2), 0, dp(2))
            isClickable = true
            isFocusable = true
            setOnClickListener { renderHistory() }
        }
        val c = card("Riwayat transaksi", reload)
        historyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(historyBox, topMargin(4))
        return c
    }

    private fun buildSaveBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            elevation = dp(10).toFloat()
            setPadding(dp(16), dp(10), dp(16), dp(14))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnEdit = actionButton("Ubah pengaturan", primary = false) { setEditing(true) }
        btnSave = actionButton("Simpan pengaturan", primary = true) { save() }
        row.addView(btnEdit, LinearLayout.LayoutParams(0, dp(52)).apply {
            weight = 0.44f
            marginEnd = dp(8)
        })
        row.addView(btnSave, LinearLayout.LayoutParams(0, dp(52)).apply { weight = 0.56f })
        bar.addView(row)
        return bar
    }

    /** Mode lihat: kolom dikunci dan tombol Simpan dimatikan sampai pengguna menekan "Ubah". */
    private fun setEditing(on: Boolean) {
        editing = on
        for (et in listOf(etKey, etPrefix, etSuffix, etNominal, etManualPkg)) {
            et.isEnabled = on
            et.alpha = if (on) 1f else 0.62f
        }
        seekDedupe?.let {
            it.isEnabled = on
            it.alpha = if (on) 1f else 0.45f
        }
        for ((_, chip) in dedupeChips) {
            chip.isClickable = on
            chip.isFocusable = on
            chip.alpha = if (on) 1f else 0.55f
        }
        for (v in listOf(btnAddMerchant, btnRemoveMerchant)) {
            v.isClickable = on
            v.isFocusable = on
            v.alpha = if (on) 1f else 0.45f
        }
        btnAddManual.isClickable = on
        btnAddManual.isFocusable = on
        btnAddManual.alpha = if (on) 1f else 0.45f
        seekBoost?.let {
            it.isEnabled = on
            it.alpha = if (on) 1f else 0.45f
        }
        switchBoost.isClickable = on
        switchBoost.isFocusable = on
        switchBoost.alpha = if (on) 1f else 0.6f
        btnSave.isEnabled = on
        btnSave.alpha = if (on) 1f else 0.4f
        btnEdit.isEnabled = !on
        btnEdit.alpha = if (on) 0.4f else 1f
    }

    // ------------------------------------------------------------------ aksi
    private fun save() {
        if (!editing) return
        commitEditor()
        if (draftProfiles.isEmpty()) { toast("Tambahkan minimal satu aplikasi merchant"); return }
        val p = Prefs.get(this)
        Prefs.saveProfiles(this, draftProfiles)
        p.edit()
            .putString("testAmount", etNominal.text.toString().filter { it.isDigit() }.ifEmpty { "15000" })
            .putInt("dedupeSeconds", pendingDedupe)
            .putBoolean("boostEnabled", pendingBoost)
            .putInt("boostPercent", pendingBoostPct)
            .apply()
        setEditing(false)
        toast("Pengaturan disimpan")
        refreshStatus()
        maybeRenderHistory(force = true)
    }

    private fun testSpeech() {
        val p = Prefs.get(this)
        val fallback = etNominal.text.toString().filter { it.isDigit() }.toLongOrNull() ?: 15000L
        p.edit().putString("testAmount", fallback.toString()).apply()

        val svc = NotifService.instance
        if (svc != null) {
            val info = svc.testFromExisting(fallback)
            Toast.makeText(this, "Listener TERHUBUNG ✔\n$info", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(
                this,
                "Listener BELUM terhubung ✘ — matikan lalu hidupkan lagi akses notifikasi.\nSuara di bawah hanya tes TTS.",
                Toast.LENGTH_LONG
            ).show()
            val say = etPrefix.text.toString() + " " + fallback + " rupiah. " + etSuffix.text.toString()
            if (!ttsReady) {
                toast("Mesin suara (TTS) belum siap / belum terpasang")
            } else {
                if (!ttsLangOk) {
                    Toast.makeText(
                        this,
                        "Suara bahasa Indonesia belum terpasang. Pasang di Pengaturan → Teks-ke-ucapan",
                        Toast.LENGTH_LONG
                    ).show()
                }
                val params = Bundle().apply {
                        putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
                    }
                    tts?.speak(say, TextToSpeech.QUEUE_FLUSH, params, "test")
            }
        }
        handler.postDelayed({ refreshStatus(); maybeRenderHistory(force = true) }, 1200)
    }

    private fun setDedupe(sec: Int) {
        val v = sec.coerceIn(0, 60)
        pendingDedupe = v
        seekDedupe?.progress = v
        updateDedupeUi(v)
    }

    private fun updateDedupeUi(sec: Int) {
        tvDedupe.text = if (sec == 0) "Tanpa jeda" else "$sec detik"
        for ((s, v) in dedupeChips) {
            val on = s == sec
            v.setTextColor(if (on) Color.WHITE else cAccent)
            v.background = rounded(if (on) cAccent else 0xFFEFF3FA.toInt(), 999)
        }
    }

    private fun updateBoostUi() {
        if (!::switchBoost.isInitialized) return
        switchBoost.text = if (pendingBoost) "Booster aktif" else "Booster mati"
        switchBoost.background = rounded(if (pendingBoost) cGreen else 0xFFEFF3FA.toInt(), 999)
        switchBoost.setTextColor(if (pendingBoost) Color.WHITE else cAccent)
        tvBoostLevel.text = if (pendingBoost) "Volume ${pendingBoostPct}%" else "Mati"
    }

    // ------------------------------------------------------------------ status
    private fun refreshStatus() {
        val p = Prefs.get(this)
        stylePill(pillAccess, "Akses notifikasi", accessEnabled())
        stylePill(pillListener, "Listener", NotifService.connected)

        val status = p.getString("lastStatus", "Belum ada aktivitas") ?: "Belum ada aktivitas"
        tvStatus.text = status
        tvStatus.setTextColor(
            when {
                status.startsWith("Diucapkan") -> cGreen
                status.startsWith("Duplikat") -> cAmber
                status.startsWith("Ditolak") || status.startsWith("Error") -> cRed
                else -> cInk
            }
        )

        val seen = p.getInt("seenCount", 0)
        val seenLast = p.getString("seenLast", "") ?: ""
        tvSeen.text = "Notifikasi terlihat: $seen" + if (seenLast.isEmpty()) "" else "  •  $seenLast"

        val lp = p.getString("lastPkg", "") ?: ""
        val lt = p.getString("lastText", "") ?: ""
        tvLast.text = if (lp.isEmpty()) {
            "Belum ada notifikasi pembayaran yang tertangkap."
        } else {
            lp + "\n" + lt
        }
        tvLast.setTextColor(if (lp.isEmpty()) cFaint else cMuted)
        updateBannerLine()
        renderHealth()
    }

    private fun updateBannerLine() {
        if (!::tvBanner.isInitialized) return
        val granted = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            tvBanner.text = "● Banner status aktif (notifikasi senyap)"
            tvBanner.setTextColor(cGreen)
        } else {
            tvBanner.text = "○ Banner status mati — ketuk untuk izinkan notifikasi"
            tvBanner.setTextColor(cAccent)
        }
    }

    // ------------------------------------------------------------------ izin banner
    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        handler.postDelayed({
            if (!isFinishing) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }, 700)
    }

    private fun onBannerClick() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            return
        }
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_NOTIF) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (granted) {
            NotifService.instance?.refreshBanner()
            toast("Banner status diaktifkan")
        } else {
            toast("Izin notifikasi ditolak — banner status tidak tampil")
        }
        refreshStatus()
    }

    // ------------------------------------------------------------------ riwayat
    private fun maybeRenderHistory(force: Boolean = false) {
        val raw = Prefs.get(this).getString("history", "") ?: ""
        if (force || raw != lastHistoryRaw) renderHistory(raw)
    }

    private fun renderHistory() {
        renderHistory(Prefs.get(this).getString("history", "") ?: "")
    }

    private fun renderHistory(raw: String) {
        lastHistoryRaw = raw
        renderRecap(raw)
        historyBox.removeAllViews()
        val lines = raw.split("\n").filter { it.isNotBlank() }.take(12)
        if (lines.isEmpty()) {
            historyBox.addView(text("Belum ada transaksi. Riwayat muncul setelah ada notifikasi pembayaran.", 12.5f, cFaint).apply {
                setPadding(0, dp(10), 0, dp(2))
            })
            return
        }
        lines.forEachIndexed { index, line ->
            val f = line.split("\t")
            if (f.size < 5) return@forEachIndexed
            val ts = f[0].toLongOrNull() ?: 0L
            val amount = f[1].toLongOrNull() ?: 0L
            val status = f[3]
            val detail = f[4]

            if (index > 0) historyBox.addView(View(this).apply {
                setBackgroundColor(cLine)
            }, LinearLayout.LayoutParams(MATCH, dp(1)).apply { topMargin = dp(2) })

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(11), 0, dp(11))
            }
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            left.addView(text("Rp " + group(amount), 15.5f, cInk, bold = true))
            left.addView(text(Prefs.label(this, f[2]) + " • " + detail, 11.5f, cFaint).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(left, LinearLayout.LayoutParams(0, WRAP).apply { weight = 1f })

            val right = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                setPadding(dp(10), 0, 0, 0)
            }
            right.addView(text(timeOf(ts), 11f, cMuted))
            right.addView(statusChip(status), LinearLayout.LayoutParams(WRAP, WRAP).apply {
                topMargin = dp(4)
                gravity = Gravity.END
            })
            row.addView(right, LinearLayout.LayoutParams(WRAP, WRAP))
            row.isClickable = true
            row.isFocusable = true
            row.setOnClickListener {
                val svc = NotifService.instance
                if (svc != null) { svc.replay(amount, f[2]); toast("Mengucapkan ulang Rp " + group(amount)) }
                else toast("Listener belum terhubung")
            }
            historyBox.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun statusChip(status: String): TextView {
        val label: String
        val bg: Int
        val fg: Int
        when (status) {
            "diucapkan" -> { label = "Diucapkan"; bg = 0xFFE7F8EE.toInt(); fg = 0xFF15803D.toInt() }
            "duplikat" -> { label = "Duplikat"; bg = 0xFFFEF3C7.toInt(); fg = 0xFFB45309.toInt() }
            "diantrekan" -> { label = "Antre"; bg = 0xFFE0EBFF.toInt(); fg = 0xFF1D4ED8.toInt() }
            else -> { label = status; bg = 0xFFEEF2F7.toInt(); fg = 0xFF475569.toInt() }
        }
        return text(label, 10.5f, fg, bold = true).apply {
            background = rounded(bg, 999)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
    }

    // ------------------------------------------------------------------ util
    private fun card(title: String, trailing: View? = null): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.WHITE, 20)
            elevation = dp(1).toFloat()
            setPadding(dp(18), dp(16), dp(18), dp(17))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) }
        }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(text(title.uppercase(Locale.ROOT), 11f, cFaint, bold = true).apply {
            letterSpacing = 0.12f
        }, LinearLayout.LayoutParams(0, WRAP).apply { weight = 1f })
        if (trailing != null) head.addView(trailing)
        c.addView(head)
        return c
    }

    private fun fieldLabel(t: String): TextView =
        text(t, 13f, 0xFF475569.toInt(), bold = true).apply { setPadding(0, dp(13), 0, 0) }

    private fun hintText(t: String): TextView =
        text(t, 11.5f, cFaint).apply {
            setPadding(0, dp(7), 0, 0)
            setLineSpacing(0f, 1.15f)
        }

    private fun input(value: String, hint: String, numeric: Boolean = false): EditText =
        EditText(this).apply {
            setText(value)
            this.hint = hint
            textSize = 15f
            setTextColor(cInk)
            setHintTextColor(cFaint)
            background = rounded(cField, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) }
        }

    private fun actionButton(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 14.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(if (primary) Color.WHITE else cAccent)
            background = if (primary) ripple(cAccent, 14, 0x40FFFFFF)
            else ripple(0xFFE7EEFC.toInt(), 14)
            isClickable = true
            isFocusable = true
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) }
            setOnClickListener { onClick() }
        }

    private fun text(t: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(color)
            typeface = Typeface.create(
                if (bold) "sans-serif-medium" else "sans-serif",
                if (bold) Typeface.BOLD else Typeface.NORMAL
            )
        }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
        }

    private fun ripple(bg: Int, radiusDp: Int, rippleColor: Int = 0x33000000): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(rippleColor), rounded(bg, radiusDp), null)

    private fun topMargin(px: Int) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(px) }

    private fun accessEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return flat.split(":").any { it.startsWith("$packageName/") }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "2.0"
    } catch (e: Exception) {
        "2.0"
    }

    private fun open(i: Intent) {
        try {
            startActivity(i)
        } catch (e: Exception) {
            toast("Tidak bisa membuka pengaturan ini di perangkat Anda")
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun group(n: Long): String =
        n.toString().reversed().chunked(3).joinToString(".").reversed()

    private fun timeOf(ts: Long): String =
        if (ts <= 0L) "" else SimpleDateFormat("HH:mm", Locale.US).format(Date(ts))

    companion object {
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        private const val REQ_NOTIF = 77

        /** Aplikasi pembayaran/merchant yang ditampilkan lebih dulu di daftar. */
        private val KNOWN_MERCHANTS = listOf(
            "com.bca.msb",
            "com.bca",
            "com.bca.mybca.omni.android",
            "id.dana",
            "com.gojek.gopay",
            "ovo.id",
            "com.shopee.id",
            "id.co.bankbkemobile.digital",
            "com.linkaja.android",
            "id.co.bri.brimo"
        )

        private val PAY_APP_WORDS = listOf(
            "merchant", "kasir", "qris", "bayar", "payment", "pay", "pos", "bank", "dompet"
        )
    }
}

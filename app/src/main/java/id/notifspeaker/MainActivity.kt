package id.notifspeaker

import android.app.Activity
import android.media.AudioAttributes
import android.media.AudioManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.widget.*
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var etPkg: EditText
    private lateinit var etKey: EditText
    private lateinit var etPrefix: EditText
    private lateinit var etSuffix: EditText
    private lateinit var tvAccess: TextView
    private lateinit var tvListener: TextView
    private lateinit var etNominal: EditText
    private lateinit var tvLast: TextView
    private lateinit var tvStatus: TextView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsLangOk = true

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = Prefs.get(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        fun label(t: String) = TextView(this).apply { text = t; setPadding(0, pad, 0, 0) }
        fun edit(v: String, hint: String) = EditText(this).apply {
            setText(v); this.hint = hint; inputType = InputType.TYPE_CLASS_TEXT
        }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }

        root.addView(TextView(this).apply { text = "Notif Speaker 1.9 (suara = volume alarm)"; textSize = 22f })

        root.addView(label("Status akses notifikasi:"))
        tvAccess = TextView(this).apply { textSize = 16f }
        root.addView(tvAccess)

        root.addView(label("Status listener (apakah benar-benar menerima notifikasi):"))
        tvListener = TextView(this).apply { textSize = 16f }
        root.addView(tvListener)

        root.addView(btn("1. Aktifkan akses notifikasi") {
            open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        root.addView(btn("Jika akses ditolak/abu-abu: izinkan pengaturan terbatas") {
            Toast.makeText(
                this,
                "Di layar berikutnya: tombol titik tiga (⋮) di kanan atas → Izinkan pengaturan terbatas",
                Toast.LENGTH_LONG
            ).show()
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        root.addView(btn("2. Matikan optimasi baterai untuk aplikasi ini") {
            open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })

        root.addView(label("Kandidat pembayaran terakhir berisi nominal Rp (kirim 1 transaksi dulu):"))
        tvLast = TextView(this)
        root.addView(tvLast)
        root.addView(label("Status pemrosesan terakhir:"))
        tvStatus = TextView(this)
        root.addView(tvStatus)
        root.addView(btn("Pakai paket ini sebagai filter") {
            val lp = p.getString("lastPkg", "") ?: ""
            if (lp.isNotEmpty()) etPkg.setText(lp)
        })

        root.addView(label("Paket aplikasi merchant (pisahkan koma bila lebih dari satu)"))
        etPkg = edit(p.getString("pkg", Prefs.DEFAULT_PKG) ?: Prefs.DEFAULT_PKG, "contoh: " + Prefs.DEFAULT_PKG)
        root.addView(etPkg)

        root.addView(label("Kata kunci (opsional, pisahkan koma, kosong = semua notifikasi berisi Rp)"))
        etKey = edit(p.getString("keyword", "") ?: "", "contoh: diterima,masuk"); root.addView(etKey)

        root.addView(label("Kalimat awal"))
        etPrefix = edit(p.getString("prefix", "Pembayaran diterima") ?: "", ""); root.addView(etPrefix)

        root.addView(label("Kalimat penutup (greeting)"))
        etSuffix = edit(p.getString("suffix", "Matur nuwun kak") ?: "", ""); root.addView(etSuffix)

        root.addView(btn("Simpan") {
            val pkg = etPkg.text.toString().trim().ifEmpty { Prefs.DEFAULT_PKG }
            etPkg.setText(pkg)
            p.edit()
                .putString("pkg", pkg)
                .putString("keyword", etKey.text.toString())
                .putString("prefix", etPrefix.text.toString())
                .putString("suffix", etSuffix.text.toString())
                .apply()
            Toast.makeText(this, "Tersimpan", Toast.LENGTH_SHORT).show()
        })
        root.addView(label("Nominal cadangan (dipakai hanya bila tidak ada notifikasi merchant di bar notifikasi)"))
        etNominal = edit(p.getString("testAmount", "15000") ?: "15000", "contoh: 15000")
        etNominal.inputType = InputType.TYPE_CLASS_NUMBER
        root.addView(etNominal)
        root.addView(btn("Tes suara (ambil dari notifikasi yang ada)") {
            val fallback = etNominal.text.toString().filter { it.isDigit() }.toLongOrNull() ?: 15000L
            p.edit().putString("testAmount", fallback.toString()).apply()
            val svc = NotifService.instance
            if (svc != null) {
                // lewat service = tes jalur yang sama dengan notifikasi asli
                val info = svc.testFromExisting(fallback)
                Toast.makeText(this, "Listener TERHUBUNG ✔\n" + info, Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(
                    this,
                    "Listener BELUM terhubung ✘ — matikan lalu hidupkan lagi akses notifikasi.\nSuara di bawah hanya tes TTS.",
                    Toast.LENGTH_LONG
                ).show()
                val say = etPrefix.text.toString() + " " + fallback + " rupiah. " + etSuffix.text.toString()
                if (!ttsReady) {
                    Toast.makeText(this, "Mesin suara (TTS) belum siap / belum terpasang", Toast.LENGTH_LONG).show()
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
            refreshStatus()
        })

        setContentView(ScrollView(this).apply { addView(root) })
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
    }

    private fun refreshStatus() {
        val p = Prefs.get(this)
        tvAccess.text = if (accessEnabled()) "AKTIF ✔" else "BELUM aktif ✘ (ketuk tombol 1)"
        val seen = p.getInt("seenCount", 0)
        tvListener.text = (if (NotifService.connected) "TERHUBUNG ✔" else "BELUM terhubung ✘") +
            "\nNotifikasi terlihat: " + seen +
            (if (seen > 0) "\nTerakhir: " + p.getString("seenLast", "") else "")
        val lp = p.getString("lastPkg", null)
        tvLast.text = if (lp == null) "(belum ada)" else lp + "\n" + p.getString("lastText", "")
        tvStatus.text = p.getString("lastStatus", "(belum ada)")
    }

    private fun accessEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return flat.split(":").any { it.startsWith("$packageName/") }
    }

    private fun open(i: Intent) {
        try {
            startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(this, "Tidak bisa membuka pengaturan ini di perangkat Anda", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}

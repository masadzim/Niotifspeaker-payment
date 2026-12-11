package id.notifspeaker

import android.app.Activity
import android.content.Intent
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
    private lateinit var tvLast: TextView
    private lateinit var tvStatus: TextView
    private var tts: TextToSpeech? = null
    private var ttsReady = false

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

        root.addView(TextView(this).apply { text = "Notif Speaker"; textSize = 22f })

        root.addView(btn("1. Aktifkan akses notifikasi") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })

        root.addView(label("Notifikasi merchant terakhir (kirim 1 transaksi dulu):"))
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
        etPkg = edit(p.getString("pkg", "com.bca.msb") ?: "com.bca.msb", "contoh: com.bca.msb"); root.addView(etPkg)

        root.addView(label("Kata kunci (opsional, pisahkan koma, kosong = semua notifikasi berisi Rp)"))
        etKey = edit(p.getString("keyword", "") ?: "", "contoh: diterima,masuk"); root.addView(etKey)

        root.addView(label("Kalimat awal"))
        etPrefix = edit(p.getString("prefix", "Pembayaran diterima") ?: "", ""); root.addView(etPrefix)

        root.addView(label("Kalimat penutup (greeting)"))
        etSuffix = edit(p.getString("suffix", "Matur nuwun kak") ?: "", ""); root.addView(etSuffix)

        root.addView(btn("Simpan") {
            p.edit()
                .putString("pkg", etPkg.text.toString())
                .putString("keyword", etKey.text.toString())
                .putString("prefix", etPrefix.text.toString())
                .putString("suffix", etSuffix.text.toString())
                .apply()
            Toast.makeText(this, "Tersimpan", Toast.LENGTH_SHORT).show()
        })
        root.addView(btn("Tes suara") {
            val say = etPrefix.text.toString() + " 15000 rupiah. " + etSuffix.text.toString()
            if (ttsReady) tts?.speak(say, TextToSpeech.QUEUE_FLUSH, null, "test")
        })

        setContentView(ScrollView(this).apply { addView(root) })
        tts = TextToSpeech(this) { s ->
            if (s == TextToSpeech.SUCCESS) { tts?.setLanguage(Locale("id", "ID")); ttsReady = true }
        }
    }

    override fun onResume() {
        super.onResume()
        val p = Prefs.get(this)
        val lp = p.getString("lastPkg", null)
        tvLast.text = if (lp == null) "(belum ada)" else lp + "\n" + p.getString("lastText", "")
        tvStatus.text = p.getString("lastStatus", "(belum ada)")
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}

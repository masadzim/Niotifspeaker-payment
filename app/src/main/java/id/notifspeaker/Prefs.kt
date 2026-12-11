package id.notifspeaker

import android.content.Context

object Prefs {
    /** Paket aplikasi Merchant BCA */
    const val DEFAULT_PKG = "com.bca.msb"

    fun get(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
}

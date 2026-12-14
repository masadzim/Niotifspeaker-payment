package id.notifspeaker

import android.content.Context

object Prefs {
    /** Paket aplikasi Merchant BCA */
    const val DEFAULT_PKG = "com.bca.msb"

    fun merchantLabel(pkg: String): String = when (pkg) {
        "com.bca.msb" -> "Merchant BCA"
        "com.bca" -> "BCA"
        "com.bca.mybca.omni.android" -> "myBCA"
        "id.dana" -> "DANA"
        "com.gojek.gopay" -> "GoPay"
        "ovo.id" -> "OVO"
        "com.shopee.id" -> "Shopee"
        else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    fun get(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
}

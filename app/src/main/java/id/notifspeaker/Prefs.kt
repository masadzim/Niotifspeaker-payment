package id.notifspeaker

import android.content.Context

object Prefs {
    fun get(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
}

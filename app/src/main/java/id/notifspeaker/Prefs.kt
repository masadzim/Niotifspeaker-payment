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

    /** Nama aplikasi dari sistem (lebih akurat), jatuh ke label bawaan bila gagal. */
    fun label(c: Context, pkg: String): String = try {
        val pm = c.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            .ifBlank { merchantLabel(pkg) }
    } catch (e: Exception) {
        merchantLabel(pkg)
    }

    fun isInstalled(c: Context, pkg: String): Boolean = try {
        c.packageManager.getApplicationInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }

    fun get(c: Context) = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- profil

    /** Satu profil merchant: paket + kalimat & kata kunci khusus merchant tersebut. */
    data class Profile(
        val pkg: String,
        val enabled: Boolean = true,
        val keyword: String = "",
        val prefix: String = "Pembayaran diterima",
        val suffix: String = "Matur nuwun kak"
    )

    /**
     * Profil tersimpan. Bila belum ada (pengguna lama), susun dari pengaturan
     * versi sebelumnya: daftar "pkg" dipisah koma + kalimat global.
     */
    fun profiles(c: Context): List<Profile> {
        val parsed = parseProfiles(get(c).getString(KEY_PROFILES, "") ?: "")
        if (parsed.isNotEmpty()) return parsed

        val sp = get(c)
        val pkgs = (sp.getString("pkg", DEFAULT_PKG) ?: DEFAULT_PKG)
            .split(Regex("[,;\\n]")).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val key = sp.getString("keyword", "") ?: ""
        val pre = sp.getString("prefix", "Pembayaran diterima") ?: ""
        val suf = sp.getString("suffix", "Matur nuwun kak") ?: ""
        return pkgs.ifEmpty { listOf(DEFAULT_PKG) }.map { Profile(it, true, key, pre, suf) }
    }

    fun saveProfiles(c: Context, list: List<Profile>) {
        val clean = list.filter { it.pkg.isNotBlank() }.distinctBy { it.pkg }
        val ed = get(c).edit().putString(KEY_PROFILES, encodeProfiles(clean))
        // Ringkasan lama tetap ditulis agar pengaturan versi sebelumnya tidak hilang.
        clean.firstOrNull()?.let { f ->
            ed.putString("pkg", clean.joinToString(", ") { it.pkg })
                .putString("keyword", f.keyword)
                .putString("prefix", f.prefix)
                .putString("suffix", f.suffix)
        }
        ed.apply()
    }

    fun profileFor(c: Context, pkg: String): Profile? =
        profiles(c).firstOrNull { it.pkg == pkg }

    /** Paket yang aktif dibaca. Bila semua profil dinonaktifkan, tidak ada yang dibaca. */
    fun activePackages(c: Context): List<String> =
        profiles(c).filter { it.enabled }.map { it.pkg }

    // ---------------------------------------------------------------- codec
    // Fungsi murni tanpa Android supaya bisa diuji unit test.

    fun encodeProfiles(list: List<Profile>): String = list.joinToString("\n") { p ->
        listOf(
            p.pkg,
            if (p.enabled) "1" else "0",
            esc(p.keyword),
            esc(p.prefix),
            esc(p.suffix)
        ).joinToString("\t")
    }

    fun parseProfiles(raw: String): List<Profile> =
        raw.split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
            val f = line.split("\t")
            if (f.size < 5 || f[0].isBlank()) null
            else Profile(f[0], f[1] != "0", unesc(f[2]), unesc(f[3]), unesc(f[4]))
        }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")

    private fun unesc(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> append('\t')
                    'n' -> append('\n')
                    '\\' -> append('\\')
                    else -> append(s[i + 1])
                }
                i += 2
            } else {
                append(ch)
                i++
            }
        }
    }

    private const val KEY_PROFILES = "profiles"
}

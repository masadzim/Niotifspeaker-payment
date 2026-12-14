package id.notifspeaker

import java.util.Locale
import kotlin.math.roundToLong

/**
 * Pengurai nominal dari teks notifikasi. Dipisah dari NotifService agar bisa
 * diuji dengan unit test tanpa perlu perangkat Android.
 */
object AmountParser {

    private val AMOUNT_RE =
        Regex("""(?:Rp\.?|IDR)\s*([0-9][0-9.,]*)\s*(ribu|rb|juta|jt)?""", RegexOption.IGNORE_CASE)

    /** Dipakai untuk menyimpan kandidat paket merchant (cukup ada "Rp" + angka). */
    val CANDIDATE_RE = Regex("""(?:Rp\.?|IDR)\s*[0-9]""", RegexOption.IGNORE_CASE)

    private val THOUSANDS_RE =
        Regex("""(?<![0-9.,])([0-9]{1,3}(?:[.,][0-9]{3})+)(?![0-9.,])""")

    private val LABELED_RE =
        Regex("""(?:sebesar|nominal|total|jumlah)\D{0,20}([0-9]{4,9})(?![0-9])""", RegexOption.IGNORE_CASE)

    private val DECIMAL_RE = Regex("""[.,][0-9]{1,2}$""")

    private val UNIT_DECIMAL_RE = Regex("""^([0-9]+)[.,]([0-9]{1,2})$""")

    private val PAY_WORDS = listOf(
        "pembayaran", "transaksi", "berhasil", "diterima", "masuk", "qris", "nominal", "sebesar"
    )

    fun parse(s: String): Long? {
        val m = AMOUNT_RE.find(s)
        if (m != null) return amountValue(m.groupValues[1], m.groupValues[2])

        val low = s.lowercase(Locale.ROOT)
        if (PAY_WORDS.none { low.contains(it) }) return null

        val m2 = THOUSANDS_RE.find(s)
        if (m2 != null) return amountValue(m2.groupValues[1], "")
        val m3 = LABELED_RE.find(s) ?: return null
        return amountValue(m3.groupValues[1], "")
    }

    fun amountValue(raw: String, unit: String): Long? {
        val mult = when (unit.lowercase(Locale.ROOT)) {
            "jt", "juta" -> 1_000_000L
            "rb", "ribu" -> 1_000L
            else -> 1L
        }
        val cleaned = raw.trim().trimEnd('.', ',')

        if (mult > 1L) {
            // "2,5 jt" -> 2.500.000, "15 rb" -> 15.000
            val dec = UNIT_DECIMAL_RE.find(cleaned)
            val value = if (dec != null) {
                dec.groupValues[1].toDouble() +
                    dec.groupValues[2].padEnd(2, '0').toDouble() / 100.0
            } else {
                cleaned.filter { it.isDigit() }.toDoubleOrNull() ?: return null
            }
            return (value * mult).roundToLong()
        }

        val digits = cleaned.replace(DECIMAL_RE, "").filter { it.isDigit() }
        return digits.toLongOrNull()?.times(mult)
    }
}

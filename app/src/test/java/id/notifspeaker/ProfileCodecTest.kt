package id.notifspeaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileCodecTest {

    private val bca = Prefs.Profile(
        pkg = "com.bca.msb",
        enabled = true,
        keyword = "diterima,qris",
        prefix = "Pembayaran diterima",
        suffix = "Matur nuwun kak"
    )

    private val dana = Prefs.Profile(
        pkg = "id.dana",
        enabled = false,
        keyword = "",
        prefix = "Masuk",
        suffix = "Terima kasih"
    )

    @Test
    fun `encode lalu parse mengembalikan data yang sama`() {
        val raw = Prefs.encodeProfiles(listOf(bca, dana))
        val back = Prefs.parseProfiles(raw)
        assertEquals(listOf(bca, dana), back)
    }

    @Test
    fun `karakter khusus tidak merusak format`() {
        val odd = Prefs.Profile(
            pkg = "com.contoh",
            enabled = true,
            keyword = "a\tb",
            prefix = "Baris satu\nbaris dua",
            suffix = "garis miring \\ dan koma, titik."
        )
        val back = Prefs.parseProfiles(Prefs.encodeProfiles(listOf(odd)))
        assertEquals(listOf(odd), back)
    }

    @Test
    fun `baris rusak diabaikan`() {
        val raw = "com.bca.msb\t1\tditerima\tAwal\tAkhir\nrusak\n\nid.dana\t0\t\tMasuk\tTerima kasih"
        val back = Prefs.parseProfiles(raw)
        assertEquals(2, back.size)
        assertEquals("com.bca.msb", back[0].pkg)
        assertEquals("id.dana", back[1].pkg)
    }

    @Test
    fun `teks kosong menghasilkan daftar kosong`() {
        assertTrue(Prefs.parseProfiles("").isEmpty())
    }
}

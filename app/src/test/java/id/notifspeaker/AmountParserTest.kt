package id.notifspeaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountParserTest {

    @Test
    fun `nominal dengan titik ribuan`() {
        assertEquals(15_000L, AmountParser.parse("Pembayaran diterima Rp 15.000"))
        assertEquals(1_500_000L, AmountParser.parse("Rp1.500.000 berhasil"))
    }

    @Test
    fun `nominal tanpa pemisah dan dengan desimal nol`() {
        assertEquals(25_000L, AmountParser.parse("QRIS masuk Rp25000"))
        assertEquals(15_000L, AmountParser.parse("Pembayaran Rp 15.000,00 diterima"))
    }

    @Test
    fun `nominal memakai satuan ribu dan juta`() {
        assertEquals(15_000L, AmountParser.parse("Transaksi berhasil Rp 15 rb"))
        assertEquals(2_500_000L, AmountParser.parse("Pembayaran diterima Rp 2,5 juta"))
        assertEquals(2_500_000L, AmountParser.parse("Pembayaran diterima Rp 2.5jt"))
        assertEquals(1_500_000L, AmountParser.parse("Pembayaran diterima Rp 1.500 ribu"))
    }

    @Test
    fun `nominal tanpa awalan Rp tetapi ada kata pembayaran`() {
        assertEquals(75_000L, AmountParser.parse("Pembayaran QRIS berhasil sebesar 75.000"))
        assertEquals(50_000L, AmountParser.parse("Transaksi masuk nominal 50000"))
    }

    @Test
    fun `teks bukan pembayaran ditolak`() {
        assertNull(AmountParser.parse("Halo, ada pesan baru"))
        assertNull(AmountParser.parse("Pembayaran berhasil")) // tanpa angka
    }

    @Test
    fun `teks remote views multi baris`() {
        val text = "Merchant BCA\nPembayaran Diterima\nRp 125.000\nID Transaksi 123"
        assertEquals(125_000L, AmountParser.parse(text))
    }
}

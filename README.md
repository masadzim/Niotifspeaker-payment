# Notif Speaker 1.4

Membacakan nominal pembayaran dari notifikasi Merchant BCA (`com.bca.msb`).

## Cara build APK
1. Buat repo GitHub baru, upload ISI folder ini (bukan folder luarnya) sehingga
   `.github/`, `app/`, `build.gradle.kts` ada di root repo.
2. Buka tab **Actions** -> workflow **Build APK** (jalan otomatis saat push).
3. Setelah hijau, unduh artifact **NotifSpeaker-v1.4-apk** -> unzip -> `app-debug.apk`.

APK memakai `app/debug.keystore` yang tetap, jadi build berikutnya bisa dipasang
menimpa versi ini. (Dari versi 1.3 atau lebih lama: uninstall dulu SEKALI.)

## Cara pakai
1. Pasang APK. Buka app.
2. Tombol 1 -> aktifkan "Notif Speaker" di Akses Notifikasi.
   Kalau ditolak/abu-abu: tombol "izinkan pengaturan terbatas".
3. Tombol 2 -> baterai: pilih "Tidak dibatasi" / matikan optimasi.
4. Cek kolom "Status akses notifikasi" = AKTIF. Tekan "Tes suara".
5. Kirim 1 transaksi QRIS. Kolom "Status pemrosesan terakhir" menunjukkan hasilnya.

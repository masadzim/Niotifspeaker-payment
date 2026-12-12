# Notif Speaker 1.9

Membacakan nominal pembayaran dari notifikasi Merchant BCA (`com.bca.msb`).

## Perubahan 1.9
- Suara TTS memakai jalur volume **ALARM**, baik untuk tes suara maupun
  notifikasi transaksi. Atur lewat Pengaturan -> Suara -> Volume alarm.
  Jika volume alarm 0, tidak ada suara.
- Menggabungkan fitur volume alarm dari cabang 1.7 dengan perbaikan
  RemoteViews dan package visibility dari 1.8.
- `versionCode` 10.

## Perubahan 1.8
- **Perbaikan utama:** Android 11+ menyembunyikan paket lain (package visibility).
  Tanpa deklarasi, `createPackageContext("com.bca.msb")` gagal dengan
  `NameNotFoundException`, sehingga RemoteViews tidak bisa di-inflate dan
  notifikasi BCA tetap tidak terbaca walau fallback 1.7 sudah ada.
  Ditambahkan `QUERY_ALL_PACKAGES` + `<queries>` untuk paket BCA.
- Hasil uji pada notifikasi BCA asli:
  `Merchant BCA | Anda telah menerima pembayaran QRIS sebesar Rp 1 dari GOPAY.`
- `versionCode` 9.

## Perubahan 1.7
- **Perbaikan utama:** notifikasi BCA Merchant dikirim dengan custom RemoteViews dan
  `android.title`/`android.text` kosong. Versi 1.6 hanya membaca extras sehingga
  nominal tidak pernah ditemukan. 1.7 menambahkan fallback: jika extras kosong,
  isi `contentView`/`bigContentView` di-inflate dengan context paket pengirim lalu
  semua `TextView` di dalamnya dibaca.
- Notifikasi biasa (yang memakai extras) tetap dibaca seperti sebelumnya.
- `versionCode` 8.

## Cara build APK
1. Buat repo GitHub baru, upload ISI folder ini (bukan folder luarnya) sehingga
   `.github/`, `app/`, `build.gradle.kts` ada di root repo.
2. Buka tab **Actions** -> workflow **Build APK** (jalan otomatis saat push).
3. Setelah hijau, unduh artifact **NotifSpeaker-v1.9-apk** -> unzip -> `app-debug.apk`.

APK memakai `app/debug.keystore` yang tetap, jadi build berikutnya bisa dipasang
menimpa versi ini. (Dari versi 1.3 atau lebih lama: uninstall dulu SEKALI.)

## Cara pakai
1. Pasang APK. Buka app.
2. Tombol 1 -> aktifkan "Notif Speaker" di Akses Notifikasi.
   Kalau ditolak/abu-abu: tombol "izinkan pengaturan terbatas".
3. Tombol 2 -> baterai: pilih "Tidak dibatasi" / matikan optimasi.
4. Cek kolom "Status akses notifikasi" = AKTIF. Tekan "Tes suara".
5. Kirim 1 transaksi QRIS. Kolom "Status pemrosesan terakhir" menunjukkan hasilnya.

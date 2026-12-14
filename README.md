# Notif Speaker 2.3

Membacakan nominal pembayaran dari notifikasi Merchant BCA (`com.bca.msb`).

## Perubahan 2.3
- **Multi-merchant**: beberapa paket aplikasi merchant dapat didaftarkan sekaligus
  (pisahkan dengan koma), misalnya Merchant BCA dan aplikasi pembayaran lain.
  Paket dari notifikasi terakhir bisa ditambahkan tanpa menghapus paket lama.
  Riwayat dan status menampilkan nama merchant sumber transaksi.
- **Rekap transaksi**: total dan jumlah transaksi hari ini, semua riwayat, serta
  rincian per merchant hari ini. Duplikat tidak dihitung. Rekap dapat dibagikan
  sebagai CSV. Riwayat tersimpan hingga 500 transaksi (sebelumnya 30).
- **Kesehatan & keandalan**: kartu pemeriksaan akses notifikasi, koneksi listener,
  optimasi baterai, izin banner, volume alarm/booster, mode Jangan Ganggu,
  kesiapan TTS bahasa Indonesia, dan aplikasi merchant terpasang. Baris bermasalah
  dapat diketuk untuk membuka pengaturan terkait.
- Ketuk baris riwayat untuk mengucapkan ulang nominal transaksi.
- `versionCode` 14.

## Perubahan 2.2
- **Banner status senyap**: notifikasi permanen yang tidak berbunyi, menampilkan
  "Notif Speaker aktif" dan status terakhir (mis. nominal yang baru diucapkan).
  Ikon status bar ikut menunjukkan aplikasi sedang berjalan. Ketuk banner untuk
  membuka aplikasi. Butuh izin notifikasi Android 13+ (diminta saat aplikasi dibuka).
- **Booster volume**: saat transaksi diucapkan, volume alarm dinaikkan otomatis
  ke target (50–100%), lalu dikembalikan seperti semula setelah selesai.
  Bisa diaktifkan/dimatikan di kartu *Booster volume*. Sudah diuji di Android 14:
  volume alarm berubah saat bicara dan kembali tepat setelah ucapan selesai.
- Baris status di kartu "Status terakhir" menunjukkan apakah banner aktif atau
  masih butuh izin notifikasi.
- `versionCode` 13.

## Perubahan 2.1
- **Ikon aplikasi baru** dari desain Notif Speaker (megaphone + lonceng).
- **Mode lihat & ubah**: saat aplikasi dibuka, semua pengaturan terkunci dan
  tombol **Simpan pengaturan dimatikan**. Tekan **Ubah pengaturan** untuk
  membuka kolom, lalu simpan. Setelah tersimpan, tombol simpan mati lagi.
- Tombol jeda anti-duplikat ikut terkunci sampai mode ubah aktif.
- `versionCode` 12.

## Perubahan 2.0
- **Jeda anti-duplikat bisa diatur**: slider 0–60 detik (default 15 detik).
  BCA mengirim setiap transaksi dua kali, jadi nominal + teks yang sama dalam
  rentang ini hanya diucapkan sekali. Geser ke **Tanpa jeda** bila setiap
  notifikasi harus selalu diucapkan (mis. banyak pembeli nominal sama).
- **Riwayat transaksi terakhir**: 12 transaksi terakhir dengan nominal, jam,
  potongan teks, dan status (Diucapkan / Duplikat / Antre).
- **UI baru**: header gradien, kartu-kartu, status berwarna (hijau/amber/merah),
  dan penyegaran status otomatis tiap 2 detik.
- Status bar atas menampilkan status akses notifikasi & listener secara langsung.
- `versionCode` 11.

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
3. Setelah hijau, unduh artifact **NotifSpeaker-v2.3-apk** -> unzip -> `app-debug.apk`.

APK memakai `app/debug.keystore` yang tetap, jadi build berikutnya bisa dipasang
menimpa versi ini. (Dari versi 1.3 atau lebih lama: uninstall dulu SEKALI.)

## Cara pakai
1. Pasang APK. Buka app.
2. Ketuk **Aktifkan akses notifikasi** → hidupkan "Notif Speaker" di Akses Notifikasi.
   Kalau ditolak/abu-abu: tombol "Buka pengaturan aplikasi".
3. Ketuk **Matikan optimasi baterai** → pilih "Tidak dibatasi" / matikan optimasi.
4. Pastikan pil **Akses notifikasi** dan **Listener** berwarna hijau. Tekan "Uji suara".
5. Pengaturan terkunci saat aplikasi dibuka: tekan **Ubah pengaturan** dulu,
   ubah nilainya, lalu **Simpan pengaturan** (tombol simpan otomatis mati lagi
   setelah tersimpan).
6. Atur **Jeda anti-duplikat** sesuai kebutuhan (default 15 detik).
7. Bila suara kurang keras: aktifkan **Booster volume**, atur kekuatan, lalu
   simpan. Volume alarm akan dinaikkan saat bicara dan dikembalikan otomatis.
8. Izinkan notifikasi saat diminta agar **banner status senyap** tampil.
9. Kirim 1 transaksi QRIS. Kartu **Status terakhir** dan **Riwayat transaksi**
   langsung menampilkan hasilnya.

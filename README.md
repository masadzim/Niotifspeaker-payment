# Notif Speaker 2.4.1

Membacakan nominal pembayaran dari notifikasi aplikasi merchant (default
Merchant BCA, `com.bca.msb`).

## Perubahan 2.4.1
- Subjudul header diganti menjadi "Nominal pembayaran Merchant langsung diucapkan"
  (tanpa menyebut BCA, karena merchant bisa lebih dari satu).
- `versionCode` 16.

## Perubahan 2.4
- **Profil per merchant**: setiap aplikasi merchant punya kata kunci, kalimat
  awal, dan kalimat penutup sendiri. Merchant bisa dinonaktifkan sementara tanpa
  dihapus. Pengaturan lama otomatis dimigrasikan menjadi profil pertama.
- **Pemilih merchant dari aplikasi terpasang**: tombol *Tambah aplikasi merchant*
  membuka daftar aplikasi di HP (ikon + nama + paket). Aplikasi pembayaran/QRIS
  muncul lebih dulu. Paket yang tidak muncul di daftar tetap bisa ditambah manual.
- **Rekap per shift**: tombol *Mulai shift* / *Tutup shift* menghitung total dan
  jumlah transaksi sejak shift dibuka, plus durasi shift. Shift terakhir tetap
  ditampilkan setelah ditutup.
- **CSV terpisah**: *Bagikan CSV shift* (hanya transaksi shift aktif/terakhir)
  dan *Bagikan CSV semua riwayat*. Berkas CSV memuat baris ringkasan total.
- **Unit test**: 10 pengujian untuk pengurai nominal (Rp, ribuan, "rb"/"juta",
  teks RemoteViews) dan format profil merchant, dijalankan otomatis di CI.
- **Rilis otomatis**: push tag `v*` (mis. `v2.4`) menerbitkan GitHub Release berisi
  APK, selain artifact Actions yang tetap ada.
- **Kunci tanda tangan tidak lagi di repo**: APK ditandatangani dari GitHub
  Secrets (`KEYSTORE_BASE64`, `NOTIF_KEYSTORE_PASSWORD`, `NOTIF_KEY_ALIAS`,
  `NOTIF_KEY_PASSWORD`). Kuncinya tetap sama seperti versi sebelumnya, jadi update
  bisa dipasang menimpa tanpa uninstall.
- `versionCode` 15.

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
2. Buat **kunci tanda tangan** (sekali saja) lalu simpan sebagai Secrets repo:
   - `KEYSTORE_BASE64` = isi `base64 -w0 app/debug.keystore`
   - `NOTIF_KEYSTORE_PASSWORD`, `NOTIF_KEY_ALIAS`, `NOTIF_KEY_PASSWORD`
   Kunci yang dipakai sekarang **sama** dengan versi 2.3, jadi APK baru tetap
   bisa dipasang menimpa tanpa uninstall. Simpan salinan kunci di tempat aman;
   bila hilang, update hanya bisa lewat uninstall.
3. Buka tab **Actions** -> workflow **Build APK** (jalan otomatis saat push).
   Unit test dijalankan sebelum APK dibuat.
4. Unduh artifact **NotifSpeaker-v2.4.1-apk** -> unzip -> `app-debug.apk`,
   atau ambil dari halaman **Releases** bila push tag `v2.4.1`.

Untuk build lokal, letakkan kunci di `app/debug.keystore` (sudah masuk
`.gitignore`, tidak ikut ter-commit).

## Catatan antivirus
Karena APK dipasang manual (sideload) dan memakai izin Akses Notifikasi, Avast
atau antivirus lain bisa menampilkannya sebagai "aplikasi mencurigakan". Ini
positif palsu; pilih **Batal/Keep**, lalu tambahkan pengecualian bila perlu.
Jangan pasang APK dari sumber selain repo/Release ini.

## Cara pakai
1. Pasang APK. Buka app.
2. Ketuk **Aktifkan akses notifikasi** → hidupkan "Notif Speaker" di Akses Notifikasi.
   Kalau ditolak/abu-abu: tombol "Buka pengaturan aplikasi".
3. Ketuk **Matikan optimasi baterai** → pilih "Tidak dibatasi" / matikan optimasi.
4. Pastikan pil **Akses notifikasi** dan **Listener** berwarna hijau. Tekan "Uji suara".
5. Pengaturan terkunci saat aplikasi dibuka: tekan **Ubah pengaturan** dulu,
   ubah nilainya, lalu **Simpan pengaturan** (tombol simpan otomatis mati lagi
   setelah tersimpan).
6. Di kartu **Merchant & profil**, ketuk **Tambah aplikasi merchant** dan pilih
   aplikasi dari daftar. Atur kata kunci serta kalimat awal/penutup khusus
   merchant tersebut, lalu simpan.
7. Atur **Jeda anti-duplikat** sesuai kebutuhan (default 15 detik).
8. Bila suara kurang keras: aktifkan **Booster volume**, atur kekuatan, lalu
   simpan. Volume alarm akan dinaikkan saat bicara dan dikembalikan otomatis.
9. Izinkan notifikasi saat diminta agar **banner status senyap** tampil.
10. Saat mulai berjualan, tekan **Mulai shift** di kartu **Rekap transaksi**.
    Setelah outlet tutup, tekan **Tutup shift**; total shift tersimpan dan bisa
    dibagikan lewat **Bagikan CSV shift**.
11. Kirim 1 transaksi QRIS. Kartu **Status terakhir** dan **Riwayat transaksi**
    langsung menampilkan hasilnya. Ketuk baris riwayat untuk mengucapkan ulang.

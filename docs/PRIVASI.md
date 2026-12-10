# Privasi dan batas layanan

Magang Pengingat adalah pendamping tidak resmi. Bukan aplikasi Kemnaker, bukan layanan yang menjamin kehadiran tercatat, dan tidak menggantikan kewajiban memeriksa situs resmi.

## Data di perangkat

- Preferensi jadwal, zona waktu, snooze dan status notifikasi.
- Empat field status resmi yang dibutuhkan: tanggal, sudah/belum tercatat, hari libur, jadwal libur; ditambah waktu/hasil pemeriksaan. Bukan salinan seluruh profil/laporan.
- Bila pengguna memilih **Simpan sesi lokal**, token sesi minimum untuk API resmi disimpan terenkripsi dengan kunci AndroidKeyStore. Cookie refresh tidak disalin oleh versi ini; token kedaluwarsa memerlukan login ulang. Ini credential akun: jangan bagikan perangkat yang terbuka kepada pihak lain.
- WebView dapat menyimpan cookie/data halaman resmi sesuai sesi login. Aplikasi tidak menyimpan kolom username/password atau merekam ketikan.

## Ke mana data dikirim

Pemeriksaan hanya ke HTTPS layanan resmi MagangHub/SIAPKerja yang dibutuhkan untuk login dan baca status akun sendiri. Situs resmi dapat memuat resource miliknya. Tidak ada server tambahan penerima password, token, isi laporan, data bank atau lokasi. Tidak ada analytics tambahan.

Izin lokasi hanya diteruskan ketika halaman presensi resmi meminta dan pengguna menyetujui. Lokasi tidak dibuat-buat, tidak dikirim untuk presensi otomatis dan tidak disimpan oleh fitur pengingat.

## Persetujuan dan putus tautan

Login saja tidak memaksa penyimpanan sesi untuk pengingat. Pengguna harus memilih penyimpanan lokal setelah berada di halaman resmi yang sudah login. Tombol putus tautan membersihkan credential lokal dan data WebView serta membatalkan pekerjaan/alarm aplikasi. Pembatalan lokal bukan pencabutan seluruh sesi SIAPKerja pada perangkat lain. Untuk mencabut akses akun secara menyeluruh gunakan pengaturan layanan resmi.

Backup aplikasi dan pemindahan data credential ke perangkat lain dinonaktifkan pada kebijakan aplikasi. Uninstall atau penghapusan data menghapus state aplikasi; perubahan kunci Keystore dapat membuat sesi tak terbaca dan membutuhkan login ulang.

## Notifikasi

Konten layar kunci dibuat generik. Menonaktifkan notifikasi atau channel alarm dapat mencegah pemberitahuan. Snooze/matikan alarm tidak pernah mencatat presensi.

Kegagalan jaringan/sesi, data beda tanggal, respons tidak valid atau data pending yang terlalu lama ditampilkan sebagai **status belum dapat diperiksa**, bukan dianggap tidak hadir. Peringatan kritis dapat berbunyi sebagai pengingat untuk memeriksa sendiri; itu bukan laporan absensi.

## Batas teknis

Interval 30 menit adalah jadwal pemeriksaan best-effort Android. Alarm 23.29 dihitung dari `datetime` dan `timezone` endpoint `/system/time` pada akun yang login, tidak dari jam HP/zona manual. Waktu belum terverifikasi berarti alarm deadline belum dijadwalkan; aplikasi meminta sinkronisasi. Alarm tepat waktu memerlukan izin khusus; fallback tidak menjamin waktu persis. Force stop, perangkat mati, Doze, kebijakan baterai produsen, DND, suara/alarm mute dan sesi resmi yang ditolak/dicabut dapat mengganggu fungsi.

API dan login pihak ketiga dapat berubah. Kompatibilitas sesi latar belakang harus diuji dengan akun/perangkat pengguna. Jangan mengandalkan aplikasi sebagai satu-satunya pengaman tenggat presensi. Tenggat 23.59 adalah pengaturan pengingat yang diminta pengguna; ini bukan verifikasi semua aturan deadline backend resmi.

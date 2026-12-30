# Privasi dan batas layanan

Magang Pengingat adalah pendamping tidak resmi. Bukan aplikasi Kemnaker, bukan layanan yang menjamin kehadiran tercatat, dan tidak menggantikan kewajiban memeriksa situs resmi.

## Data di perangkat

- Preferensi jadwal, zona waktu, snooze dan status notifikasi.
- Empat field status resmi yang dibutuhkan: tanggal, sudah/belum tercatat, hari libur, jadwal libur; ditambah waktu/hasil pemeriksaan. Bukan salinan seluruh profil/laporan.
- Bila pengguna memilih **Simpan sesi resmi**, token API, ID pemilik terverifikasi dan persetujuan pembaruan disimpan terenkripsi dengan AndroidKeyStore. Setelah persetujuan, aplikasi boleh memakai cookie pada endpoint refresh API resmi yang dikelola WebView untuk memperbarui token akun yang sama; cookie tidak disalin ke vault. Sesi lama memerlukan izin pembaruan sekali pada menu Akun. Membatalkan tidak menghapus sesi. Cookie tidak tersedia, akun tidak cocok atau sesi dicabut server memerlukan pemeriksaan halaman resmi; tidak ada login tersembunyi atau penyimpanan password. Ini credential akun: jangan bagikan perangkat yang terbuka kepada pihak lain.
- WebView dapat menyimpan cookie/data halaman resmi sesuai sesi login. Aplikasi tidak menyimpan kolom username/password atau merekam ketikan.

## Ke mana data dikirim

Permintaan hanya ke HTTPS layanan resmi MagangHub/SIAPKerja untuk login, pembaruan token yang diizinkan, membaca akun/riwayat sendiri dan pengiriman laporan yang dikonfirmasi pengguna. Pembaruan token memakai POST /auth/refresh di API resmi dan GET /users/me untuk memverifikasi pemilik peserta sebelum rotasi; tidak mengulang transaksi laporan, survei, pengunduran diri, unggahan atau logout. Diagnosis tetap GET-only tanpa pembaruan sesi. Situs resmi dapat memuat resource miliknya. Tidak ada server tambahan penerima password, token, isi laporan, data bank atau lokasi. Tidak ada analytics tambahan.

Form presensi native meminta izin lokasi hanya setelah tindakan pengguna. Lokasi diambil dari GPS, atau dari Wi-Fi dan jaringan seluler lewat layanan lokasi Android bila GPS tidak mendapat sinyal; sumber dan akurasinya ditampilkan sebelum dikirim. Koordinat asli diperiksa kesegaran dan indikasi mock; pemeriksaan ini bukan jaminan anti-manipulasi perangkat. Laporan, alasan izin dan koordinat hanya dikirim ke API resmi setelah tinjauan dan konfirmasi eksplisit. Kirim otomatis opsional23.00 memerlukan laporan yang disetujui untuk tanggal itu dan sesi akun yang sama; bukan deklarasi kehadiran berulang otomatis. Input form sementara berada dalam memori/saved instance state untuk rotasi. Template yang sengaja disimpan dan laporan terjadwal disimpan terenkripsi AndroidKeyStore/AES-GCM, tidak masuk backup dan dihapus saat putus tautan. Profil, riwayat dan isi laporan tidak dicatat ke log atau cache profil permanen.

## Modul peserta native dan data lokal tambahan

Kurikulum, evaluasi, uang saku, survei, pengumuman, peringatan dan status pengunduran diri dibaca melalui sesi akun sendiri; tidak mengakses roster peserta/admin. Informasi rekening hanya ditampilkan tersamarkan. Data akun/profil dan isi jawaban tidak ditulis ke log.

Status baca pengumuman dan penutupan peringatan disimpan lokal sebagai key/fingerprint hash per akun. Membaca pengumuman tidak mengubah data server. Isi yang berubah tampil baru kembali. Marker pengiriman survei/pengunduran diri yang belum pasti dapat disimpan agar login ulang, rotasi atau process death tidak mengizinkan duplikasi; bukan penyimpanan isi jawaban/token. Marker tidak pasti sengaja tidak dihapus dengan putus tautan agar pengiriman tidak terulang tanpa verifikasi.

Jawaban survei berada di memori selama Activity/rotasi, dikirim hanya setelah tinjauan dan konfirmasi eksplisit ke endpoint resmi dengan versi schema yang sama. Aturan schema yang belum didukung menutup seluruh pengiriman, bukan mengubah pertanyaan atau mengirim sebagian. Tidak ada fallback halaman web survei. Dukungan native terbatas bukan klaim kompatibilitas penuh SurveyJS atau keberhasilan pengiriman pada akun pengguna.

Pengajuan pengunduran diri berdampak pada kepesertaan. Surat dipilih melalui pemilih berkas sistem; aplikasi tidak meminta akses seluruh penyimpanan. PDF/JPG/PNG diverifikasi tipe, header dan ukuran, dibaca terbatas saat pengguna mengonfirmasi pengajuan. Surat diunggah hanya ke API resmi; tidak masuk repo/build/telemetry. Hasil ambigu harus diperiksa lewat status resmi tanpa kirim ulang otomatis. Pembatalan pengunduran diri hanya dibaca oleh peserta; mentor/operator menjalankan kewenangannya sendiri.

Panduan teks, gambar dan PDF yang disertakan berasal dari publikasi panduan peserta resmi, tersedia offline. Asset publik bukan rekaman akun pengguna. Izin redistribusi/logo belum merupakan jaminan hukum dari aplikasi pendamping.

## Izin lokasi latar untuk jadwal23.00

Hanya fitur kirim otomatis yang meminta lokasi presisi sepanjang waktu setelah pengguna membuka fitur itu. Izin foreground diminta dahulu; Android11+ memerlukan pilihan pada Pengaturan. Pengguna boleh menolak dan tetap memakai presensi manual. Lokasi asli (GPS dulu, lalu Wi-Fi atau seluler) dicari pada satu pekerjaan terjadwal, maksimal 2 menit, bukan pelacakan terus-menerus. Tidak tersedia, mock atau terlalu lama berarti tidak dikirim. Android dapat menunda pekerjaan; keberhasilan23.00 tidak dijamin. Batal tidak dapat menarik kembali permintaan yang sudah dikirim; hasil tak pasti harus diperiksa pada riwayat.

## Jadwal kirim

Laporan yang ditulis untuk tanggal tertentu disimpan terenkripsi di perangkat bersama template dan tidak ikut ekspor template. Menyimpan jadwal untuk tanggal mendatang adalah persetujuan mengirim laporan itu sekali pada tanggal tersebut; jadwal untuk hari yang sedang berjalan tetap meminta persetujuan. Persetujuan terikat pada akun yang menyimpannya, dan dapat ditarik dengan membatalkan atau menghapus jadwal. Notifikasi pengingat tidak memuat isi laporan. Putus tautan membatalkan persetujuan tetapi mempertahankan teks, sama seperti template; pengguna dapat menghapus tiap laporan.

## Simulasi uang saku

Simulasi dihitung di perangkat dari riwayat presensi dan data klaim akun sendiri; tidak ada data tambahan yang dikirim. Besaran yang diketik pengguna disimpan di preferensi lokal bersama ID peserta agar tidak dipakai akun lain, dan dapat dihapus dari dialog yang sama. Hasil simulasi tidak disimpan. Nominal resmi pada respons klaim tetap tidak ditampilkan.

## Persetujuan dan putus tautan

Login saja tidak memaksa penyimpanan sesi untuk pengingat. Pengguna harus memilih penyimpanan lokal setelah berada di halaman resmi yang sudah login. Tombol putus tautan membersihkan credential lokal dan data WebView serta membatalkan pekerjaan/alarm aplikasi. Pembatalan lokal bukan pencabutan seluruh sesi SIAPKerja pada perangkat lain. Untuk mencabut akses akun secara menyeluruh gunakan pengaturan layanan resmi.

Backup aplikasi dan pemindahan data credential ke perangkat lain dinonaktifkan pada kebijakan aplikasi. Uninstall atau penghapusan data menghapus state aplikasi; perubahan kunci Keystore dapat membuat sesi tak terbaca dan membutuhkan login ulang.

## Notifikasi

Notifikasi memakai visibility privat. Isi laporan pribadi dan identitas akun tidak dimasukkan ke pesan notifikasi; pengumuman resmi ditampilkan sebagai teks aman. Menonaktifkan notifikasi/channel, DND dan pengaturan banner dapat mencegah pemberitahuan muncul/berbunyi. Snooze/matikan alarm tidak pernah mencatat presensi.

Fitur Notifikasi laporan & pengumuman bersifat opt-in terpisah. Pemeriksaan GET berkala membandingkan status review akun sendiri dan pengumuman resmi aktif; bukan push real-time, bukan semua event backend yang sudah terbukti lengkap. Baseline pertama senyap. State deduplikasi menyimpan namespace akun dan ID yang di-hash beserta status minimum/fingerprint, tanpa isi laporan atau credential. Pergantian akun/sesi memulai baseline baru; putus tautan menghapus state dan notifikasi review. Notifikasi yang gagal diizinkan tidak dianggap sudah terkirim. Tidak ada data peserta dikirim ke server tambahan.

Kegagalan jaringan/sesi, data beda tanggal, respons tidak valid atau data pending yang terlalu lama ditampilkan sebagai **status belum dapat diperiksa**, bukan dianggap tidak hadir. Peringatan kritis dapat berbunyi sebagai pengingat untuk memeriksa sendiri; itu bukan laporan absensi.

## Batas teknis

Interval 30 menit adalah jadwal pemeriksaan best-effort Android. Alarm23.29 dan jadwal23.00 memakai instant `datetime` endpoint `/system/time`; zona WIB/WITA/WIT ditentukan dari provinsi/kabupaten lokasi magang pada profil akun resmi. Tidak memakai zona HP, alamat domisili, atau GPS untuk menentukan zona. Profil tidak lengkap/konflik membuat jadwal diblokir. Zona berubah membatalkan persetujuan jadwal lama. Tanggal API tidak sesuai tanggal lokasi tetap dianggap belum terverifikasi. Waktu belum terverifikasi berarti alarm deadline belum dijadwalkan; aplikasi meminta sinkronisasi. Alarm tepat waktu memerlukan izin khusus; fallback tidak menjamin waktu persis. Force stop, perangkat mati, Doze, kebijakan baterai produsen, DND, suara/alarm mute dan sesi resmi yang ditolak/dicabut dapat mengganggu fungsi.

API dan login pihak ketiga dapat berubah. Kompatibilitas sesi latar belakang harus diuji dengan akun/perangkat pengguna. Jangan mengandalkan aplikasi sebagai satu-satunya pengaman tenggat presensi. Tenggat 23.59 adalah pengaturan pengingat yang diminta pengguna; ini bukan verifikasi semua aturan deadline backend resmi.

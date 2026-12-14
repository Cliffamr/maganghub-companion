# Magang Pengingat

Pendamping MagangHub **tidak resmi**, Android native dengan inti Rust. Tidak berafiliasi dengan Kemnaker. Backend/data presensi tetap pada layanan resmi; kirim otomatis hanya berjalan untuk laporan bertanggal yang isinya dipilih dan disetujui pengguna hari itu.

## Perilaku yang dituju

- Notifikasi pengecekan presensi tiap 30 menit dalam rentang jam pilihan.
- Alarm kritis pukul **23.29** (30 menit sebelum 23.59), menggunakan instant `datetime` dari `/system/time` pada sesi akun yang login dan zona WIB/WITA/WIT dari lokasi magang di profil resmi. Bukan jam HP, domisili, GPS atau zona manual.
- Pengingat berhenti untuk hari itu setelah API resmi mengonfirmasi sudah presensi atau hari libur/off-day. Pemeriksaan hari berikutnya tetap dijadwalkan.
- Snooze 10 menit, matikan alarm, buka form presensi native.
- Template kegiatan sendiri disimpan terenkripsi. Pilih/konfirmasi kegiatan nyata, lalu izinkan kirim otomatis23.00 waktu server untuk tanggal itu saja. Bukan pengisian harian tanpa persetujuan.
- Kirim otomatis mencoba sekali; harus ada sesi valid, status belum tercatat dan GPS asli terbaru. Diperlukan izin lokasi presisi sepanjang waktu. Gagal/tertunda lewat23.09/uncertain tidak diulang otomatis; gunakan manual.
- Kalender memakai periode magang dan legenda status resmi; status persetujuan kehadiran dibedakan dari status laporan. Laporan terkirim dibaca sebagai detail teks, bukan form/GPS.
- Notifikasi laporan disetujui/perlu revisi/ditolak dan pengumuman resmi dapat diaktifkan terpisah. Aplikasi memeriksa API akun sendiri setiap30menit dan memunculkan notifikasi Android saat perubahan terdeteksi. **Bukan push real-time**; sinkronisasi pertama hanya baseline riwayat, tidak mengirim notifikasi lama. Tidak ada kontrak native FCM/inbox universal yang terbukti. Transisi di antara pemeriksaan dapat terlewat.
- Jaringan/error/sesi berakhir/data lama adalah **status tidak diketahui**, bukan belum presensi.
- Alarm kritis dapat memberi peringatan aman saat status belum dapat diperiksa; bunyi maksimal 60 detik. Ini bukan klaim peserta belum hadir.

## Rilis 0.8.1 — sesi hilang dan pemulihan

[Unduh 0.8.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.8.1-test). Source `5b641d7`, versi 0.8.1/code16: 229 JVM + 228 native, 57 tes APK release, upgrade 0.8.0 ke 0.8.1 tanpa uninstall dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.8.0; signer sama. Memperbaiki satu jalur kehilangan sesi yang masuk akal (pembacaan tidak lagi membuat kunci Keystore baru yang menimpa kunci lama), mencatat alasan sesi hilang atau pembaruan token gagal di Akun dan Diagnosis, dan memulihkan sesi otomatis untuk akun yang sama saat dashboard resmi dibuka setelah persetujuan sekali. Jam kirim otomatis dapat dipilih (00.00–23.50, bawaan 23.00); jendela kirim 10 menit dari jam itu dan persetujuan tetap per tanggal. Penyebab sebenarnya di HP nyata belum terbukti; jika sesi hilang lagi, baca "Penyebab sesi tidak tersedia" di Diagnosis.

## Rilis 0.8.0 — sesi lebih tahan, ringkasan periode, template per hari

[Unduh 0.8.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.8.0-test). Source `ff0b068`, versi 0.8.0/code15: 211 JVM + 225 native, 57 tes APK release, upgrade 0.7.2 ke 0.8.0 tanpa uninstall dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.7.2; signer sama. Belum diuji di HP nyata: SSO, GPS fisik, perilaku latar OEM, notifikasi peringatan sesi, dan nama field foto profil.

- **Pembaruan sesi proaktif + peringatan.** Selama pengingat, pemantauan review, atau kirim otomatis aktif, pekerja latar tiap 30 menit memperbarui token resmi lebih awal (30 menit sebelum habis) lewat jalur renewal yang sama dan dengan persetujuan yang sama. Bila token sudah habis dan tidak dapat diperbarui, satu notifikasi (maksimal tiap 6 jam) meminta Anda masuk lagi; notifikasi itu **bukan** tanda belum presensi. Tidak ada login tersembunyi dan tidak ada pengulangan permintaan bisnis.
- **Ringkasan periode ini** di Akun dan Perkembangan: hadir/izin disetujui, menunggu, perlu revisi, ditolak, tidak hadir, belum diisi, hari libur. Dihitung hanya dari riwayat resmi sampai hari ini; gagal dimuat berarti tidak ada angka.
- **Foto profil** hanya bila profil resmi membawa URL HTTPS pada host kemnaker.go.id; diambil anonim, tanpa token, disimpan di memori saja. Nama field foto belum terverifikasi dengan akun nyata, jadi avatar inisial tetap dipakai bila tidak ada.
- **Template per hari kerja**: tiap template boleh diberi hari (Sen–Min); hanya penanda, tidak mengaktifkan kirim otomatis. Backup tetap kompatibel dengan 0.7.x bila hari tidak dipakai.
- **Salin dari laporan sebelumnya** di form presensi: mengisi draf dari laporan resmi terakhir yang sudah dikirim. Pernyataan tetap harus dicentang ulang dan pengiriman tetap manual.

## Rilis 0.7.2 — poles tampilan native

[Unduh 0.7.2 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.7.2-test). Biru, label, ID, rute, kebijakan kirim dan data tidak berubah. Kartu dan tombol lebih halus, Beranda memakai kartu hero "Hari Ini" dengan ikon status, navigasi bawah berpil, tanggal terpilih di Riwayat menjadi lingkaran fokus, form presensi dikelompokkan. Source `40a768f`, versi 0.7.2/code14: 196 JVM + 225 native, 57 tes APK release, upgrade 0.7.1 ke 0.7.2 tanpa uninstall dan matriks layout terang/gelap lulus di CI. Tampilan baru hanya diuji pada fixture, belum di HP nyata. Pasang menimpa 0.7.1; signer sama.

## Rilis 0.7.1 — pembaruan sesi native

[Unduh 0.7.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.7.1-test). Token yang mendekati kedaluwarsa diperbarui lewat endpoint refresh API resmi dengan cookie API yang dikelola WebView, **setelah persetujuan pengguna sekali** di Akun (Izinkan pembaruan sesi). Pemilik dan peran peserta diperiksa sebelum token baru diterima; rotasi akun yang sama tidak mengganti draf, template atau persetujuan jadwal per tanggal. Tidak ada pengulangan otomatis laporan, survei, unggahan, pengunduran diri atau logout; diagnosis tetap hanya GET. Source `cfdb19b`: 196 JVM + 225 native, 57 tes APK release lulus. SSO/cookie di HP nyata belum diuji; sesi yang dicabut server tetap memerlukan masuk resmi.

## Rilis 0.7.0 — mode malam dan empat menu

[Unduh 0.7.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.7.0-test). Tema Sistem/Terang/Gelap (Akun, Tema aplikasi; default Sistem, preferensi lokal). Akun dipisah menjadi identitas, Informasi Magang dan koneksi. Uang Saku, Evaluasi Bulanan dan Kurikulum memakai pemilih periode ringkas dengan panah 48dp, tanggal lengkap dan label terpisah; halaman Uang Saku tetap baca-saja. Source `695464e`: 194 JVM + 206 native, 38 tes APK release, matriks 10 konfigurasi terang/gelap (224 PNG). Foto remote belum ditambahkan; avatar inisial dipakai.

## Rilis 0.6.2 — panah kembali ringkas

[Unduh 0.6.2 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.6.2-test). Tombol Kembali besar diganti panah kiri kecil di samping judul pada tujuh layar peserta dan diagnosis; area sentuh tetap 48dp dan nama aksesibel "Kembali". Tidak ada perubahan API, sesi, template/draf, GPS atau persetujuan kirim. Source `3e28c97`: 194 JVM + 191 native lulus.

## Rilis 0.6.1 — perapian UI native

[Unduh 0.6.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.6.1-test). Perapian berdasarkan sembilan temuan audit: Beranda memprioritaskan status dan tindakan hari ini, label dan error kolom lebih jelas, kontras dan fokus diperjelas, kalender tetap tujuh kolom dengan target 44dp pada 320dp, keyboard tidak menutup editor, diagnosis dikelompokkan. Source `8d335de`: 194 JVM + 189 native lulus. Pasang menimpa 0.6.0 tanpa uninstall; signer sama.

## Rilis0.6.0 — perlindungan data lokal

[Unduh0.6.0 dan peringatan instalasi](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.6.0-test). Signing tetap, backup–restore template melalui SAF, draft terenkripsi dengan pemulihan eksplisit, diagnosis native aman. Logout mempertahankan template dan mencabut jadwal/draft pribadi. Exacte4db6dd:193JVM+180native lulus;20tes tambahan pada APK release dan penggantian tanpa uninstall mempertahankan fixture terenkripsi.

Sertifikat tetap baru berbeda dari0.5.x. Jangan uninstall sebelum menyalin template/isian penting; backup JSON baru tidak tersedia pada APK lama. Backup tidak membawa kredensial atau persetujuan kirim. Uji akun nyata/GPSfisik/background OEM tetap diperlukan.

## Rilis0.5.3 — konfirmasi izin

[Unduh0.5.3 dan catatan instalasi](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.3-test). Kedua pilihan izin memerlukan dialog Kirim izin ini? dengan Batal/Ya, kirim izin. Ketukan awal, pembatalan, Back dan rotasi tidak mengirim. Exact1b05faa:188JVM+157emulator lulus. Sertifikat berbeda dari0.5.2; simpan template/data lokal sebelum memilih uninstall. Paket signing tetap/backup/draf/diagnosis belum termasuk.

## Rilis0.5.2 — label Kehadiran

[Unduh0.5.2 dan catatan instalasi](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.2-test). Dropdown: Hadir / Tidak Hadir Dengan Keterangan / Tidak Hadir Tanpa Keterangan; mapping API tetap. Exactc40a0b3:188JVM+154emulator lulus. Sertifikat berbeda dari0.5.1; simpan template/data lokal sebelum memilih uninstall. Screenshot dropdown terverifikasi tersedia pada rilis.

## Hotfix0.5.1 — profil akun

[Unduh hotfix dan catatan instalasi](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.1-test). Parser role mengikuti kapitalisasi resmi, pesan gagal akun lengkap, identitas lama tidak terbawa pergantian sesi. Exact788d284:188JVM+152emulator lulus. Penyebab respons akun pengguna belum diketahui; akun nyata tetap perlu dicoba. Sertifikat berbeda dari0.5.0: simpan template/data lokal sebelum memilih uninstall.

## Rilis uji 0.5.0

[Unduh APK dan catatan batas fitur](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.0-test). Exact source `04bdfe4`, CI penuh:185JVM+147emulator lulus. Rilis ini masih uji; survei native parsial, GPS/SSO akun nyata belum diverifikasi. Sertifikat berbeda dari0.4: jangan uninstall sebelum menyimpan template/data lokal penting. Rilis lama tetap tersedia.

## Fitur peserta — source 0.5

Implementasi native baru: Kurikulum dan Fokus Pembelajaran per periode; Evaluasi Bulanan dan Evaluasi Akhir baca-saja; Uang Saku peserta (kesiapan, rincian hari, status pengajuan, rekening tersamarkan); Survei; pengumuman dengan indikator baru/sudah dibaca; peringatan dan pengawasan; profil/penempatan; pengunduran diri dengan surat dan konfirmasi; panduan peserta offline beserta gambar/PDF. Navigasi empat tab tetap mengikuti peran peserta. Mentor mengajukan uang saku dan permohonan pembatalan pengunduran diri; aplikasi peserta tidak diberi aksi tersebut.

**Batas survei:** daftar/detail dan pengiriman native memakai schema resmi berversi. Renderer saat ini mendukung text/comment/radio/dropdown/checkbox/rating/boolean, panel/pages serta kondisi boolean terbatas. Bukan seluruh SurveyJS2.5.36: matrix, file, validasi/ekspresi kompleks, pilihan dinamis, lokalisasi dan aturan lain yang belum didukung memblokir seluruh pengiriman. Tidak ada pertanyaan rekaan, jawaban parsial, atau fallback WebView survei. Pengiriman tidak pasti tetap terkunci lintas login ulang sampai status resmi terverifikasi.

Bagian ini menjelaskan source pengembangan, **bukan jaminan seluruh fitur sudah tersedia pada APK terakhir atau berhasil pada akun nyata**. Lihat Releases untuk versi APK yang benar dan `docs/TEST-EVIDENCE.md` untuk source SHA/hasil uji. Unduhan sertifikat, edit identitas/rekening dan aksi admin tidak ditambahkan tanpa kontrak peserta yang terbukti. Putus tautan lokal berbeda dari logout resmi Monev/SSO.

## Login dan privasi

Login dilakukan pengguna pada halaman HTTPS SIAPKerja di dalam WebView resmi. Callback SSO tidak diganti. Aplikasi tidak membaca kolom password, memasang JavaScript-native bridge, atau mengirim password ke server.

Setelah login, pengguna memilih apakah sesi resmi boleh disimpan **secara lokal** untuk pemeriksaan status dan tindakan form yang dikonfirmasi sendiri. Token disimpan dengan AES/GCM dan kunci AndroidKeyStore. Sejak 0.7.1, token yang mendekati kedaluwarsa dapat diperbarui lewat endpoint refresh API resmi setelah persetujuan pengguna; bila pembaruan tidak mungkin, aplikasi meminta login ulang. Tidak ada backend penyimpan sesi, pengiriman telemetry tambahan, data peserta contoh, maupun credential di source/build CI. Backup aplikasi dimatikan.

API resmi yang dipakai untuk pengingat: `GET https://monev-api.maganghub.kemnaker.go.id/api/v1/users/me/home` dan `GET /system/time` melalui sesi akun yang sama. Waktu server disimpan bersama titik penghitung monotonik dan identitas boot; cache maksimum 24 jam, tidak ditebak dari jam HP. Jika clock belum valid, alarm deadline belum dijadwalkan. Refresh tanpa cookie API tidak didukung; token yang tidak dapat diperbarui meminta login ulang. Aplikasi tidak mengakses daftar peserta/admin. Form presensi/laporan dan riwayat dirender native mengikuti web resmi. Pengiriman manual setelah tinjauan dan tombol Kirim; pengiriman terjadwal setelah persetujuan isi/tanggal pada layar Kegiatan & Kirim Otomatis. Lokasi GPS asli diambil setelah izin eksplisit; tidak ada lokasi palsu. Draft/revisi mengikuti kontrak endpoint resmi. Riwayat memakai periode bulanan yang dimulai dari tanggal awal magang pada profil resmi, termasuk periode lintas bulan; kegagalan atau hasil kirim tidak pasti tidak dianggap sukses dan tidak diulang otomatis.

**Login WebView, refresh sesi background dan aturan layanan pihak ketiga harus diverifikasi dengan akun/perangkat pengguna.** Login yang pernah berhasil pada alat audit bukan bukti login aplikasi ini sudah lolos. Provider dapat mengubah atau menolak integrasi; aplikasi harus gagal aman dan meminta login ulang.

## Izin Android

- **Notifikasi:** diperlukan pada Android 13+.
- **Alarm & pengingat tepat waktu:** special access untuk jadwal 23.29. Jika ditolak, aplikasi menggunakan fallback dan menjelaskan ketidakpresisiannya.
- **Lokasi:** hanya setelah pengguna memilih Tambahkan lokasi pada form presensi native atau menyetujui permintaan halaman resmi.
- Tidak meminta akses kontak, SMS, seluruh penyimpanan, overlay atau bypass Jangan Ganggu.

WorkManager dapat ditunda Doze/penghemat baterai; interval 30 menit bukan jaminan tepat detik. Alarm/suara bergantung izin dan pengaturan perangkat. Perangkat mati, force stop, jaringan putus, sesi dicabut dan kebijakan baterai produsen bisa mencegah pengingat. Buka aplikasi kembali sesudah force stop; periksa izin dan zona waktu sebelum mengandalkan alarm.

## Build

- JDK 17, Gradle 8.11.1, Android SDK 35/build tools35.0.0.
- NDK `27.2.12479018`, Rust stable, targets `aarch64-linux-android` dan `x86_64-linux-android`.
- `cargo test --manifest-path rust-core/Cargo.toml --locked`.
- Build native `.so` menggunakan linker NDK API26 dengan 16KB page alignment, letakkan di `app/src/main/jniLibs/{arm64-v8a,x86_64}`.
- `gradle testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest`.
- Workflow `.github/workflows/android.yml` melakukan host Rust checks, build dua ABI, Android test/lint, emulator smoke, APK signature dan alignment check. Selalu baca hasil run sebenarnya, bukan README ini.

`ACCEPTANCE.md` berisi batas dan matriks bukti. File ini menyatakan sasaran/kontrak, **bukan laporan bahwa semua sudah teruji**.

## Distribusi

APK uji (pre-release `-test`) untuk sideload, bukan release Play Store. Jangan mengunggah ke Play sebelum aturan provider, penandatanganan release, kebijakan exact alarm/foreground service, privasi dan acceptance perangkat terpenuhi. Repo publik maupun privat tidak boleh berisi password/token, surat pribadi, roster atau screenshot akun nyata. Sejak 0.6.0 APK ditandatangani kunci tetap (sertifikat SHA-256 `fa27489e5520f95eb4c5864f0eeb1c5db1c4ea8d9c3b9d05646901615fbe379c`), sehingga pembaruan menimpa tanpa uninstall; APK 0.5.x memakai sertifikat berbeda, periksa sebelum upgrade. Uninstall menghapus sesi/pengaturan/template lokal, bukan data resmi MagangHub.

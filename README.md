<div align="center">

# Magang Pengingat

**Pendamping tidak resmi untuk presensi dan laporan MagangHub — Android native, inti Rust.**

[![Rilis terbaru](https://img.shields.io/github/v/release/Cliffamr/maganghub-companion?label=rilis&color=0759D8)](https://github.com/Cliffamr/maganghub-companion/releases)
[![Build Android](https://github.com/Cliffamr/maganghub-companion/actions/workflows/android.yml/badge.svg)](https://github.com/Cliffamr/maganghub-companion/actions/workflows/android.yml)
[![Matriks layout](https://github.com/Cliffamr/maganghub-companion/actions/workflows/ui-layout.yml/badge.svg)](https://github.com/Cliffamr/maganghub-companion/actions/workflows/ui-layout.yml)
![Android native](https://img.shields.io/badge/Android-native-3DDC84?logo=android&logoColor=white)
![Kotlin + Rust](https://img.shields.io/badge/Kotlin%20%2B%20Rust-inti%20native-555555)
![Pre-release uji](https://img.shields.io/badge/status-pre--release%20uji-orange)
![Tidak resmi](https://img.shields.io/badge/Kemnaker-tidak%20berafiliasi-lightgrey)

[![Unduh APK 0.24.1](https://img.shields.io/badge/Unduh_APK-0.24.1-0759D8?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Cliffamr/maganghub-companion/releases/download/v0.24.1-test/magang-pengingat-0.24.1-test.apk)

[Cara pasang](#unduh-dan-pasang) · [Fitur](#yang-dilakukan-aplikasi) · [Batas](#batas-yang-perlu-diketahui) · [Riwayat rilis](#riwayat-rilis) · [Privasi](#login-dan-privasi) · [Build](#build)

</div>

> [!IMPORTANT]
> Aplikasi ini **tidak resmi** dan **tidak berafiliasi dengan Kemnaker**. Backend dan data presensi tetap pada layanan resmi. Kirim otomatis hanya berjalan untuk **laporan bertanggal** yang isinya ditulis dan dijadwalkan sendiri oleh pengguna.

---

## Unduh dan pasang

| Versi | Unduh | Keterangan |
|---|---|---|
| **0.24.1** (pre-release) | [**APK, 6,9 MB**](https://github.com/Cliffamr/maganghub-companion/releases/download/v0.24.1-test/magang-pengingat-0.24.1-test.apk) · [catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.24.1-test) | Terbaru: Beranda lebih cepat, jadwal kirim per tanggal, simulasi uang saku, tampilan baru |
| 0.16.0 (stabil) | [APK, 6,8 MB](https://github.com/Cliffamr/maganghub-companion/releases/download/v0.16.0-test/magang-pengingat-0.16.0-test.apk) · [catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.16.0-test) | Versi stabil terakhir, tanpa fitur-fitur di atas |

**Cara pasang** (Android 8.0 ke atas, HP 64-bit):

1. Buka halaman ini di HP, lalu ketuk **APK** pada tabel di atas.
2. Buka berkas yang terunduh. Jika Android menanyakan, izinkan pemasangan dari browser yang Anda pakai.
3. Ketuk **Pasang**, buka **Magang Pengingat**, lalu masuk dengan akun MagangHub Anda.

Unduh hanya dari repo ini. Untuk memeriksa keaslian berkas, cocokkan dengan `SHA256SUMS` di halaman catatan rilisnya.

- Pasang **menimpa** rilis sebelumnya tanpa uninstall; data lokal (sesi, template, draf terenkripsi) dipertahankan.
- Sertifikat penanda tangan tetap sejak 0.6.0, SHA-256 `fa27489e5520f95eb4c5864f0eeb1c5db1c4ea8d9c3b9d05646901615fbe379c`.
- APK 0.5.x memakai sertifikat berbeda: **jangan uninstall** sebelum menyalin template dan isian penting.
- Bukan rilis Play Store. Lihat [Distribusi](#distribusi).

> [!WARNING]
> Tampilan, sesi, GPS, dan perilaku latar baru diuji pada fixture dan emulator di CI. **Belum diuji di HP nyata dengan akun nyata**: SSO, GPS fisik, perilaku latar OEM, notifikasi peringatan sesi, dan nama field foto profil.

## Yang dilakukan aplikasi

- ⏰ **Pengecekan presensi tiap 30 menit** dalam rentang jam pilihan, lewat notifikasi.
- 🚨 **Alarm kritis pukul 23.29** (30 menit sebelum 23.59). Memakai instant `datetime` dari `/system/time` pada sesi akun yang login dan zona WIB/WITA/WIT dari lokasi magang di profil resmi. Bukan jam HP, domisili, GPS, atau zona manual.
- ✅ **Berhenti untuk hari itu** setelah API resmi mengonfirmasi sudah presensi atau hari libur/off-day. Pemeriksaan hari berikutnya tetap dijadwalkan.
- 😴 **Snooze 10 menit**, matikan alarm, atau buka form presensi native.
- 📝 **Template kegiatan sendiri**, disimpan terenkripsi. Dapat diberi hari kerja (Sen–Min) dan dicadangkan/dipulihkan lewat SAF.
- 🗓️ **Jadwal kirim**: pilih template atau tulis laporan baru, lalu tentukan **tanggal dan jamnya**. Satu laporan per tanggal, paling jauh 60 hari ke depan. Menyimpan jadwal untuk tanggal mendatang berarti menyetujui laporan itu dikirim pada harinya; jadwal untuk hari yang sedang berjalan tetap diminta persetujuannya.
- 📤 **Kirim otomatis terjadwal** pada **jam yang dipilih pengguna** (00.00–23.50, bawaan 23.00), hanya untuk tanggal yang disetujui pengguna. Jendela kirim 10 menit dari jam itu; bukan pengisian harian tanpa persetujuan.
- 📅 **Kalender dan riwayat** memakai periode magang dan legenda status resmi. Status persetujuan kehadiran dibedakan dari status laporan. Laporan terkirim dibaca sebagai detail teks.
- 🔔 **Notifikasi laporan** disetujui / perlu revisi / ditolak dan pengumuman resmi, dapat diaktifkan terpisah.
- 📊 **Ringkasan periode ini** di Akun dan Perkembangan, dihitung hanya dari riwayat resmi sampai hari ini.
- 💰 **Simulasi uang saku** per periode dari presensi yang tercatat, dengan potongan per alasan. Perkiraan, bukan angka resmi.
- 🔐 **Sesi tahan lama**: pembaruan token, pemulihan sesi, dan alasan kegagalan tercatat (lihat [Login dan privasi](#login-dan-privasi)).

## Batas yang perlu diketahui

> [!NOTE]
> Jaringan, error, sesi berakhir, atau data lama adalah **status tidak diketahui**, **bukan** "belum presensi".

- Saat dibuka, Beranda menampilkan status terakhir yang sudah dikonfirmasi server beserta jamnya, lalu memperbaruinya. "Belum diisi" hanya ditampilkan ulang bila pemeriksaannya belum lewat 45 menit.
- Kirim otomatis **mencoba sekali**. Harus ada sesi valid, status belum tercatat, dan lokasi asli HP yang baru (GPS, atau Wi-Fi dan seluler bila GPS tidak mendapat sinyal); diperlukan izin lokasi presisi sepanjang waktu. Gagal, tertunda melewati jendela 10 menit, atau hasil tidak pasti **tidak diulang otomatis**; gunakan jalur manual.
- Notifikasi review dan pengumuman **bukan push real-time**. Aplikasi memeriksa API akun sendiri tiap 30 menit; transisi di antara pemeriksaan dapat terlewat. Sinkronisasi pertama hanya baseline riwayat, tidak mengirim notifikasi lama. Tidak ada kontrak native FCM/inbox universal yang terbukti.
- Alarm kritis dapat memberi peringatan aman saat status belum dapat diperiksa; bunyi maksimal 60 detik. Ini bukan klaim peserta belum hadir.
- Android dapat menunda pekerjaan latar; aplikasi tidak menjanjikan pengiriman tepat detik.

## Riwayat rilis

Setiap tautan membawa catatan, hash, dan bukti uji rilis tersebut. Sumber dan angka uji berasal dari CI, bukan klaim penerimaan di HP nyata.

### 0.24.1 — Beranda langsung menampilkan status terakhir

Beranda tidak lagi menampilkan "Mengecek laporan hari ini" setiap kali dibuka. Status terakhir yang dikonfirmasi server tetap tampil beserta jamnya, lalu diperbarui di belakang layar. Data yang ditampilkan kartu itu diminta bersamaan dan lebih dulu; peringatan dan ringkasan aktivitas menyusul. "Belum diisi" hanya ditampilkan ulang bila pemeriksaannya belum lewat 45 menit.

[Unduh 0.24.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.24.1-test). Source `6182af5`, versi 0.24.1/code44: 318 JVM + 273 native, 57 tes APK release, upgrade 0.16.0 ke 0.24.1 tanpa uninstall, dan matriks layout lulus di CI. Pasang menimpa versi sebelumnya; signer sama. Pre-release: belum diuji di HP nyata.

### 0.24.0 — tampilan datar, jadwal langsung disetujui, simulasi uang saku

Sudut kecil yang sama di semua layar, bilah bawah datar yang menempel di tepi layar, dan **Kirim Otomatis** dengan panel hari ini serta halaman **Jadwal baru**. **Menyimpan jadwal untuk tanggal mendatang kini berarti menyetujuinya**; jadwal untuk hari yang sedang berjalan tetap meminta persetujuan, dan jadwal dari versi sebelumnya perlu dibuka dan disimpan sekali. Menu **Uang Saku** mendapat simulasi per periode dari presensi yang tercatat, dengan potongan per alasan; sumber dan batasnya ada di [PARITY-ALLOWANCE](docs/PARITY-ALLOWANCE.md). Angkanya perkiraan, bukan angka resmi.

[Unduh 0.24.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.24.0-test). Source `442ac15`, versi 0.24.0/code43: 306 JVM + 265 native, 57 tes APK release, upgrade 0.16.0 ke 0.24.0 tanpa uninstall, dan matriks layout lulus di CI. Pasang menimpa versi sebelumnya; signer sama. Pre-release: belum diuji di HP nyata.

### 0.23.0 — layar kirim otomatis yang lebih sederhana

**Kegiatan & Kirim Otomatis** kini berupa dua daftar: **Jadwal kirim** dan **Template saya**. **Tambah jadwal** menanyakan laporannya, tanggalnya, lalu jamnya. Mengetuk satu jadwal atau template membuka halaman isinya, yang hanya menampilkan tombol yang bisa dipakai saat itu. Izin yang belum aktif diminta satu per satu; jam bawaan serta ekspor dan impor ada di **Pengaturan lain**. **Simpan template** memperbarui template yang dibuka, tidak lagi membuat salinan, dan penanda hari hanya tampil pada template yang sudah memakainya. Persetujuan pada harinya tetap diperlukan.

[Unduh 0.23.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.23.0-test). Source `aa3113b`, versi 0.23.0/code42: 295 JVM + 258 native, 57 tes APK release, upgrade 0.16.0 ke 0.23.0 tanpa uninstall, dan matriks layout lulus di CI. Pasang menimpa versi sebelumnya; signer sama. Pre-release: belum diuji di HP nyata.

### 0.22.0 — tanggal dan jam kirim untuk tiap template

Pilih template lalu ketuk **Kirim template pada tanggal dan jam**: tiap template dapat diberi tanggal dan jam kirim sendiri, juga untuk beberapa tanggal. Isi template disalin ke laporan tanggal itu; template aslinya tetap ada, dan perubahan template sesudahnya tidak mengubah laporan yang sudah dibuat. Daftar template kini tetap tampil saat menulis laporan khusus tanggal dan dapat disalin ke dalamnya. Persetujuan pada harinya tetap diperlukan.

[Unduh 0.22.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.22.0-test). Source `ce878ab`, versi 0.22.0/code41: 295 JVM + 256 native, 57 tes APK release, upgrade 0.16.0 ke 0.22.0 tanpa uninstall, dan matriks layout lulus di CI. Pasang menimpa versi sebelumnya; signer sama. Pre-release: belum diuji di HP nyata.

### 0.21.0 — laporan khusus tanggal

Di **Kegiatan & Kirim Otomatis**, pilih tanggal lalu tulis laporan hanya untuk tanggal itu, tanpa membuat template. Beberapa tanggal dapat disiapkan sekaligus. Pada harinya muncul notifikasi untuk meninjau dan menyetujui (bawaan mulai sekitar 17.00, enam jam sebelum jam kirim); setelah disetujui, laporan terkirim lewat jalur kirim otomatis yang sama. Tanpa persetujuan tidak ada yang dikirim. Hasil "belum pasti" kini hanya menutup penjadwalan untuk tanggalnya sendiri, bukan tanggal berikutnya.

[Unduh 0.21.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.21.0-test). Source `bba13ea`, versi 0.21.0/code40: 294 JVM + 254 native, 57 tes APK release, upgrade 0.16.0 ke 0.21.0 tanpa uninstall, dan matriks layout lulus di CI. Pasang menimpa versi sebelumnya; signer sama. Pre-release: belum diuji di HP nyata.

### 0.20.1 — perbaikan jam server

Server MagangHub tidak lagi mengirim zona waktu bersama `/system/time` (teramati 29 Desember 2026), sehingga versi sebelumnya menolak jamnya: Beranda dan ringkasan gagal dimuat, form laporan terblokir, alarm 23.29 dan kirim otomatis tidak terjadwal. Sekarang hanya jamnya yang dipakai; zona tetap dari lokasi magang di profil resmi. Jadwal kirim otomatis yang sempat dibatalkan harus dibuat ulang.

[Unduh 0.20.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.20.1-test). Source `9c9abc9`, versi 0.20.1/code39: 287 JVM + 247 native, 57 tes APK release, upgrade 0.16.0 ke 0.20.1 tanpa uninstall, dan matriks layout lulus di CI. Pasang menimpa versi sebelumnya; signer sama. Pre-release: belum diuji di HP nyata.

### 0.20.0 — cek dan pasang pembaruan dari dalam aplikasi

Akun > Pembaruan aplikasi menampilkan versi terpasang, pilihan "Termasuk pre-release (versi uji)" (mati secara bawaan) dan tombol "Cek update". Pemeriksaan harian hanya memberi notifikasi. APK hanya diunduh dari rilis repo ini setelah Anda memilih "Unduh & pasang", lalu dicocokkan dengan SHA256SUMS, nama paket, tanda tangan dan versi yang lebih baru sebelum Android meminta konfirmasi pemasangan. Berlaku mulai 0.20.0; versi ini sendiri dipasang manual.

[Unduh 0.20.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.20.0-test). Source `4ec8f57`, versi 0.20.0/code38: 282 JVM + 246 native, 57 tes APK release, upgrade 0.16.0 ke 0.20.0 tanpa uninstall, dan matriks layout lulus di CI. Pasang menimpa versi sebelumnya; signer sama. Pre-release: belum diuji di HP nyata.

### 0.19.0 — kartu status melayang, widget monokrom, disetujui beruntun

Kartu di atas navigasi bawah menampilkan status laporan hari ini dan jadwal kirim otomatis (isi sama dengan widget); ketuk saat belum diisi untuk langsung membuka formulir. Widget ikut gaya Kaca monokrom bila tidak transparan. Ringkasan periode di Perkembangan menampilkan jumlah hari kerja disetujui beruntun dari riwayat resmi.

[Unduh 0.19.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.19.0-test). Source `a69b368`, versi 0.19.0/code37: 276 JVM + 243 native, 57 tes APK release, upgrade 0.16.0 ke 0.19.0 tanpa uninstall, dan matriks layout lulus di CI. Pasang menimpa versi sebelumnya; signer sama. Pre-release: belum diuji di HP nyata.

### 0.18.1 — navigasi bawah tanpa sorotan ganda

Saat tab ditekan atau digeser, pil sorotan langsung pindah ke tab yang disentuh dan kotak abu "ditekan" dihapus, jadi hanya ada satu sorotan. Berlaku di gaya Klasik dan Kaca monokrom.

[Unduh 0.18.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.18.1-test). Source `f4e55f1`, versi 0.18.1/code36: 275 JVM + 242 native, 57 tes APK release, upgrade 0.16.0 ke 0.18.1 tanpa uninstall, dan matriks layout lulus di CI. Pasang menimpa versi sebelumnya; signer sama. Pre-release: belum diuji di HP nyata.

### 0.18.0 — gaya "Kaca monokrom"

Gaya tampilan baru di Akun > Gaya tampilan: hitam-putih bersih dengan judul besar, kartu abu membulat, tombol pil, dan navigasi bawah berupa kaca buram yang melayang di atas isi halaman (blur di Android 12+). Biru hanya untuk tombol utama dan status; berlaku di semua menu, mode terang dan gelap. Gaya lama tetap ada sebagai "Klasik" (bawaan).

[Unduh 0.18.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.18.0-test). Source `6d02cf2`, versi 0.18.0/code35: 275 JVM + 241 native, 57 tes APK release, upgrade 0.16.0 ke 0.18.0 tanpa uninstall, matriks layout terang/gelap plus tangkapan gaya mono lulus di CI. Pasang menimpa 0.16.0/0.17.0; signer sama. Pre-release: belum diuji di HP nyata.

### 0.17.0 — panduan izin saat pertama dibuka

Saat aplikasi pertama dibuka, satu pop up "Izin aplikasi" menyebut izin yang belum diberikan beserta alasannya, lalu meminta notifikasi dan lokasi presisi, lokasi sepanjang waktu untuk kirim otomatis, dan alarm tepat waktu sesuai urutan Android. Setiap langkah bisa dilewati; "Nanti" menutupnya untuk seterusnya. Pengguna lama melihatnya sekali setelah update, hanya bila masih ada izin yang kurang.

[Unduh 0.17.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.17.0-test). Source `65c4fba`, versi 0.17.0/code34: 272 JVM + 239 native, 57 tes APK release, upgrade 0.16.0 ke 0.17.0 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.16.0; signer sama. Pre-release: belum diuji di HP nyata.

### 0.16.0 — tampilan Uang Saku dirapikan

Uang saku yang sudah diajukan tampil per bagian seperti halaman resmi: banner status, ringkasan hari dibayar dengan persentase dan bilah kemajuan, kotak Dibayar/Tidak dibayar, kategori per tanggal yang dibuka dengan ketukan, dan rekening penerima yang disamarkan.

[Unduh 0.16.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.16.0-test). Source `b147558`, versi 0.16.0/code33: 269 JVM + 238 native, 57 tes APK release, upgrade 0.15.1 ke 0.16.0 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.15.1; signer sama.

### 0.15.1 — kirim otomatis lebih andal

Kirim otomatis menunggu GPS asli hingga 2 menit di dalam jendela kirim, mencari terus sampai dapat, dan memberi tahu sebab gagal (Lokasi mati, lokasi palsu, atau tanpa sinyal). Tetap satu kali kirim, tanpa kirim ulang otomatis.

[Unduh 0.15.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.15.1-test). Source `5faaa01`, versi 0.15.1/code32: 265 JVM + 238 native, 57 tes APK release, upgrade 0.15.0 ke 0.15.1 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.15.0; signer sama.

### 0.15.0 — pintasan cepat

Tekan lama ikon aplikasi untuk "Isi laporan hari ini", "Riwayat", atau "Draf AI". Notifikasi pengingat punya tombol "Isi sekarang" yang membuka formulir hari ini.

[Unduh 0.15.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.15.0-test). Source `272462a`, versi 0.15.0/code31: 262 JVM + 238 native, 57 tes APK release, upgrade 0.14.1 ke 0.15.0 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.14.1; signer sama.

### 0.14.1 — semua dialog dirapikan

[Unduh 0.14.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.14.1-test). Source `3ce5ad6`, versi 0.14.1/code30: 262 JVM + 235 native, 57 tes APK release, upgrade 0.14.0 ke 0.14.1 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.14.0; signer sama.

- **Dialog**: semua modal memakai permukaan aplikasi (putih/navy, sudut 28dp) dengan tombol huruf biasa yang tebal. Kolom di dialog draf AI berbentuk kotak seperti kolom laporan; petunjuk kunci API tidak lagi terpotong.

### 0.14.0 — widget gelap ala HyperOS

[Unduh 0.14.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.14.0-test). Source `9b61f1e`, versi 0.14.0/code29: 262 JVM + 235 native, 57 tes APK release, upgrade 0.13.1 ke 0.14.0 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.13.1; signer sama.

- **Widget** kini kotak hitam seperti widget jam/baterai HyperOS: status besar, lencana bulat berwarna (✓ ! • –), teks lebih ringkas. Mode transparan memakai tata letak yang sama.

### 0.13.1 — widget lebih rapi, mode transparan

[Unduh 0.13.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.13.1-test). Source `afe5c1f`, versi 0.13.1/code28: 262 JVM + 235 native, 57 tes APK release, upgrade 0.13.0 ke 0.13.1 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.13.0; signer sama.

- **Widget**: garis aksen berwarna sesuai status, judul lebih besar, pemisah, sudut lebih bulat.
- **Widget transparan**: nyalakan di Akun → Pengingat perangkat. Teks putih berbayang di atas wallpaper.

### 0.13.0 — UI lebih berwarna, mode malam dirapikan

[Unduh 0.13.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.13.0-test). Source `365d335`, versi 0.13.0/code27: 261 JVM + 234 native, 57 tes APK release, upgrade 0.12.0 ke 0.13.0 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.12.0; signer sama.

- **Warna**: ikon menu punya warna per fitur (teal, oranye, ungu, hijau, merah muda, biru). Latar bergradien lembut. Kartu "Hari Ini" bergradien biru ke indigo. Tombol tetap biru.
- **Mode malam**: latar navy lebih dalam, kartu lebih jelas terpisah dari latar, garis tepi tipis, aksen lebih terang. Kontras teks tetap minimal 4.5:1.

### 0.12.0 — notifikasi evaluasi & uang saku, pengingat jam tertentu, draf AI

[Unduh 0.12.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.12.0-test). Source `68ebb33`, versi 0.12.0/code26: 261 JVM + 234 native, 57 tes APK release, upgrade 0.11.0 ke 0.12.0 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.11.0; signer sama.

- **Notifikasi** laporan & pengumuman kini juga memberi tahu saat Mentor mengubah evaluasi bulanan atau status uang saku berubah (pemeriksaan tiap 30 menit).
- **Pengingat** bisa "Tiap 30 menit" atau "Jam tertentu" (maksimal 5 jam). Tunda 10 menit tetap ada.
- **Draf AI (Gemini)** di form laporan harian: tulis poin kegiatan, AI mengisi tiga kolom. Memakai kunci API Gemini milik Anda yang disimpan terenkripsi di HP. Poin dikirim langsung dari HP ke Google. Draf tidak pernah dikirim otomatis.

### 0.11.0 — widget lebih informatif

[Unduh 0.11.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.11.0-test). Source `6bc2f94`, versi 0.11.0/code25: 253 JVM + 233 native, 57 tes APK release, upgrade 0.10.2 ke 0.11.0 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.10.2; signer sama.

- **Widget** kini menampilkan tanggal hari ini (waktu server), status kirim otomatis hari ini (terjadwal, terkirim, gagal beserta alasan, dll.) dan status pengingat. Ukuran baru dua baris; widget lama perlu diperbesar.

### 0.10.2 — alasan kirim otomatis gagal, izin widget Xiaomi

[Unduh 0.10.2 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.10.2-test). Source `95a4227`, versi 0.10.2/code24: 252 JVM + 233 native, 57 tes APK release, upgrade 0.10.1 ke 0.10.2 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.10.1; signer sama.

- **Notifikasi "Periksa laporan terjadwal" kini menyebut alasannya** (misalnya GPS belum tersedia).
- **Xiaomi/POCO/Redmi**: halaman Pengingat menjelaskan izin "Pintasan layar utama" dan punya tombol "Buka izin aplikasi"; tombol tambah widget kini memberi pesan bila ditolak.

### 0.10.1 — widget terlihat di HyperOS

[Unduh 0.10.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.10.1-test). Source `d789afc`, versi 0.10.1/code23: 252 JVM + 232 native, 57 tes APK release, upgrade 0.10.0 ke 0.10.1 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.10.0; signer sama.

- **Widget terdaftar agar terbaca pemilih widget Xiaomi (HyperOS)**; hanya sistem Android yang boleh memperbaruinya. Kini dengan gambar pratinjau.
- **Tombol "Tambahkan widget ke layar utama"** di halaman Pengingat; launcher menampilkan konfirmasinya sendiri.

### 0.10.0 — widget layar utama

[Unduh 0.10.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.10.0-test). Source `f97220c`, versi 0.10.0/code22: 252 JVM + 231 native, 57 tes APK release, upgrade 0.9.2 ke 0.10.0 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.9.2; signer sama.

- **Widget "Laporan hari ini"**: Sudah diisi, Belum diisi (batas 23.59), Hari libur, atau Belum login, dari pemeriksaan resmi terakhir beserta jamnya. Status yang belum terverifikasi tertulis "Belum dapat diperiksa".
- Ketuk untuk membuka aplikasi; tanpa nama atau data pribadi, tanpa aksi kirim.

### 0.9.2 — Riwayat seperti tab, kapsul bisa digeser

[Unduh 0.9.2 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.9.2-test). Source `62788e1`, versi 0.9.2/code21: 249 JVM + 230 native, 57 tes APK release, upgrade 0.9.1 ke 0.9.2 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.9.1; signer sama.

- **Riwayat Kehadiran memakai kapsul navigasi yang sama** dengan "Riwayat" tersorot; pindah tab tanpa animasi pindah layar.
- **Kapsul bisa digeser**: tahan, geser kiri/kanan, angkat jari untuk pindah tab. Ketuk dan TalkBack tetap sama.

### 0.9.1 — Uang Saku dimuat, ringkasan ringkas

[Unduh 0.9.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.9.1-test). Source `626c3a2`, versi 0.9.1/code20: 247 JVM + 228 native, 57 tes APK release, upgrade 0.9.0 ke 0.9.1 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.9.0; signer sama.

- **Uang Saku tidak lagi gagal dengan "kode: klaim.halaman".** Daftar klaim diminta sekali seperti situs resmi, tanpa menafsirkan nomor halaman dari server; pemeriksaan akun dan periode tetap ketat.
- **Ringkasan periode** kini kotak dua kolom (angka besar, label kecil); angka nol tampil netral.
- **Label navigasi bawah** tetap satu baris.

### 0.9.0 — kaca ringan, navigasi kapsul

[Unduh 0.9.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.9.0-test). Source `f9aa1c4`, versi 0.9.0/code19: 247 JVM + 228 native, 57 tes APK release, upgrade 0.8.3 ke 0.9.0 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.8.3; signer sama.

- **Latar gradasi biru lembut** dan **kartu bergaya kaca ringan** (semi-transparan, tepi terang, tanpa blur); kontras teks tetap ≥ 4.5:1 di semua versi Android.
- **Navigasi bawah kapsul melayang** yang tidak menutupi konten.
- **Animasi halus** saat menekan tombol dan berpindah tab; mati otomatis bila animasi sistem dimatikan.
- Kolom isian dan kalender tetap solid. Dinilai dari screenshot fixture CI, belum di HP pengguna.

### 0.8.3 — Uang Saku: kode penyebab

[Unduh 0.8.3 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.8.3-test). Source `26b457c`, versi 0.8.3/code18: 247 JVM + 228 native, 57 tes APK release, upgrade 0.8.2 ke 0.8.3 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.8.2; signer sama.

- **Kode penyebab terlihat.** Galat Uang Saku kini menyebut kode bentuk tetap (tanpa nilai data, nominal, atau rekening); Diagnosis menampilkan "Uang Saku, kegagalan terakhir".
- **Bentuk data wajar diterima:** tanggal periode klaim berupa timestamp pada hari yang sama, dan angka hari berupa string digit. Akun atau periode lain tetap ditolak.
- **Baris informasi opsional** yang bentuknya tak terduga menjadi "Belum dapat dipastikan", tidak menggagalkan seluruh layar. Tetap baca-saja, tanpa nominal.
- Catatan jujur: API resmi tidak dapat dipanggil dari lingkungan pengembangan; belum terbukti di akun nyata.

### 0.8.2 — token ditolak server, kolom form

[Unduh 0.8.2 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.8.2-test). Source `5fa8eb9`, versi 0.8.2/code17: 239 JVM + 228 native, 57 tes APK release, upgrade 0.8.1 ke 0.8.2 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.8.1; signer sama.

- **Token ditolak server kini diperbarui.** Sebelumnya pembaruan hanya berdasarkan waktu kedaluwarsa token, sehingga respons 401 padahal sesi WebView masih hidup tidak memicu apa pun dan layar menampilkan "belum terverifikasi". Kini 401 memicu pembaruan dari cookie WebView dan permintaan baca diulang **satu kali**. Kirim presensi/laporan, survei, logout, dan pengunduran diri tidak pernah diulang otomatis.
- **Penyebab tampil di pesan error dan Diagnosis** (kode saja) bila pembaruan tetap gagal.
- **Kolom wajib tidak merah palsu:** kolom yang belum disentuh tidak lagi merah hanya karena data dimuat ulang.
- Catatan jujur: akar masalah disimpulkan dari analisis kode dan Diagnosis 0.8.1; belum terbukti di HP/akun nyata.

### 0.8.1 — sesi hilang, pemulihan, jam kirim

[Unduh 0.8.1 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.8.1-test). Source `5b641d7`, versi 0.8.1/code16: 229 JVM + 228 native, 57 tes APK release, upgrade 0.8.0 ke 0.8.1 tanpa uninstall, dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.8.0; signer sama.

- **Sesi tidak lagi tertimpa.** Membaca sesi terenkripsi tidak membuat kunci Keystore baru yang menimpa kunci lama (juga untuk template/jadwal kirim otomatis).
- **Alasan tercatat** (kode saja, tanpa token/cookie/data akun) sebagai "Penyebab sesi tidak tersedia" dan "Penyebab pembaruan token gagal" di Akun dan Diagnosis.
- **Pemulihan otomatis** untuk akun yang sama saat dashboard resmi dibuka, setelah persetujuan sekali. Akun lain tetap memakai dialog; Putus tautan mencabut izin.
- **Jam kirim dapat dipilih** (00.00–23.50, bawaan 23.00); jendela 10 menit dari jam itu, persetujuan tetap per tanggal.
- Penyebab hilangnya sesi di HP nyata **belum terbukti**; bila terulang, baca "Penyebab sesi tidak tersedia" di Diagnosis.

### 0.8.0 — sesi lebih tahan, ringkasan periode, template per hari

[Unduh 0.8.0 dan catatan](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.8.0-test). Source `ff0b068`, versi 0.8.0/code15: 211 JVM + 225 native, 57 tes APK release, upgrade 0.7.2 ke 0.8.0 tanpa uninstall dan matriks layout terang/gelap lulus di CI. Pasang menimpa 0.7.2; signer sama.

- **Pembaruan sesi proaktif + peringatan.** Selama pengingat, pemantauan review, atau kirim otomatis aktif, pekerja latar tiap 30 menit memperbarui token resmi lebih awal (30 menit sebelum habis) lewat jalur renewal yang sama dan dengan persetujuan yang sama. Bila token habis dan tidak dapat diperbarui, satu notifikasi (maksimal tiap 6 jam) meminta masuk lagi; notifikasi itu **bukan** tanda belum presensi. Tidak ada login tersembunyi dan tidak ada pengulangan permintaan bisnis.
- **Ringkasan periode ini** di Akun dan Perkembangan: hadir/izin disetujui, menunggu, perlu revisi, ditolak, tidak hadir, belum diisi, hari libur. Gagal dimuat berarti tidak ada angka.
- **Foto profil** hanya bila profil resmi membawa URL HTTPS pada host `kemnaker.go.id`; diambil anonim, tanpa token, hanya di memori. Nama field foto belum terverifikasi dengan akun nyata, jadi avatar inisial dipakai bila tidak ada.
- **Template per hari kerja**: hanya penanda, tidak mengaktifkan kirim otomatis. Backup tetap kompatibel dengan 0.7.x bila hari tidak dipakai.
- **Salin dari laporan sebelumnya** di form presensi: mengisi draf dari laporan resmi terakhir yang sudah dikirim. Pernyataan tetap harus dicentang ulang dan pengiriman tetap manual.

### 0.7.x — tampilan native dan pembaruan sesi

- **0.7.2 — poles tampilan.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.7.2-test). Biru, label, ID, rute, kebijakan kirim, dan data tidak berubah. Kartu dan tombol lebih halus, Beranda memakai kartu hero "Hari Ini" dengan ikon status, navigasi bawah berpil, tanggal terpilih di Riwayat menjadi lingkaran fokus, form presensi dikelompokkan. Source `40a768f`, 0.7.2/code14: 196 JVM + 225 native, 57 tes APK release, upgrade dari 0.7.1 tanpa uninstall, matriks layout lulus. Hanya diuji pada fixture.
- **0.7.1 — pembaruan sesi native.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.7.1-test). Token yang mendekati kedaluwarsa diperbarui lewat endpoint refresh API resmi dengan cookie API yang dikelola WebView, **setelah persetujuan pengguna sekali** di Akun (Izinkan pembaruan sesi). Pemilik dan peran peserta diperiksa sebelum token baru diterima; rotasi akun yang sama tidak mengganti draf, template, atau persetujuan jadwal per tanggal. Tidak ada pengulangan otomatis laporan, survei, unggahan, pengunduran diri, atau logout; diagnosis tetap hanya GET. Source `cfdb19b`: 196 JVM + 225 native, 57 tes APK release. SSO/cookie di HP nyata belum diuji; sesi yang dicabut server tetap memerlukan masuk resmi.
- **0.7.0 — mode malam dan empat menu.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.7.0-test). Tema Sistem/Terang/Gelap (Akun, Tema aplikasi; default Sistem, preferensi lokal). Akun dipisah menjadi identitas, Informasi Magang, dan koneksi. Uang Saku, Evaluasi Bulanan, dan Kurikulum memakai pemilih periode ringkas dengan panah 48dp; Uang Saku tetap baca-saja. Source `695464e`: 194 JVM + 206 native, 38 tes APK release, matriks 10 konfigurasi terang/gelap (224 PNG). Saat itu foto remote belum didukung (kini terbatas, lihat 0.8.0).

### 0.6.x — perlindungan data lokal dan perapian

- **0.6.2 — panah kembali ringkas.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.6.2-test). Tombol Kembali besar diganti panah kiri kecil di samping judul pada tujuh layar peserta dan diagnosis; area sentuh tetap 48dp dan nama aksesibel "Kembali". Tidak ada perubahan API, sesi, template/draf, GPS, atau persetujuan kirim. Source `3e28c97`: 194 JVM + 191 native.
- **0.6.1 — perapian UI native.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.6.1-test). Berdasarkan sembilan temuan audit: Beranda memprioritaskan status dan tindakan hari ini, label dan error kolom lebih jelas, kontras dan fokus diperjelas, kalender tetap tujuh kolom dengan target 44dp pada 320dp, keyboard tidak menutup editor, diagnosis dikelompokkan. Source `8d335de`: 194 JVM + 189 native. Pasang menimpa 0.6.0; signer sama.
- **0.6.0 — perlindungan data lokal.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.6.0-test). Signing tetap, backup–restore template melalui SAF, draf terenkripsi dengan pemulihan eksplisit, diagnosis native aman. Logout mempertahankan template dan mencabut jadwal/draf pribadi. Source `e4db6dd`: 193 JVM + 180 native; 20 tes tambahan pada APK release; penggantian tanpa uninstall mempertahankan fixture terenkripsi. **Sertifikat tetap baru berbeda dari 0.5.x**: jangan uninstall sebelum menyalin template/isian penting; backup JSON baru tidak tersedia pada APK lama. Backup tidak membawa kredensial atau persetujuan kirim.

### 0.5.x — rilis uji awal

Semua rilis 0.5.x memakai sertifikat berbeda dari 0.6.0 ke atas; simpan template/data lokal sebelum memilih uninstall.

- **0.5.3 — konfirmasi izin.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.3-test). Kedua pilihan izin memerlukan dialog "Kirim izin ini?" dengan Batal / Ya, kirim izin. Ketukan awal, pembatalan, Back, dan rotasi tidak mengirim. Source `1b05faa`: 188 JVM + 157 emulator.
- **0.5.2 — label Kehadiran.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.2-test). Dropdown: Hadir / Tidak Hadir Dengan Keterangan / Tidak Hadir Tanpa Keterangan; mapping API tetap. Source `c40a0b3`: 188 JVM + 154 emulator.
- **0.5.1 — hotfix profil akun.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.1-test). Parser role mengikuti kapitalisasi resmi, pesan gagal akun lengkap, identitas lama tidak terbawa pergantian sesi. Source `788d284`: 188 JVM + 152 emulator. Penyebab respons akun pengguna belum diketahui; akun nyata tetap perlu dicoba.
- **0.5.0 — rilis uji pertama.** [Unduh](https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.0-test). Source `04bdfe4`: 185 JVM + 147 emulator. Survei native parsial; GPS/SSO akun nyata belum diverifikasi. Rilis lama tetap tersedia.

## Fitur peserta

Implementasi native: Kurikulum dan Fokus Pembelajaran per periode; Evaluasi Bulanan dan Evaluasi Akhir baca-saja; Uang Saku peserta (kesiapan, rincian hari, status pengajuan, rekening tersamarkan); Survei; pengumuman dengan indikator baru/sudah dibaca; peringatan dan pengawasan; profil/penempatan; pengunduran diri dengan surat dan konfirmasi; panduan peserta offline beserta gambar/PDF. Navigasi empat tab mengikuti peran peserta. Mentor mengajukan uang saku dan permohonan pembatalan pengunduran diri; aplikasi peserta tidak diberi aksi tersebut.

> [!NOTE]
> **Batas survei.** Daftar/detail dan pengiriman native memakai schema resmi berversi. Renderer saat ini mendukung text/comment/radio/dropdown/checkbox/rating/boolean, panel/pages, serta kondisi boolean terbatas. Bukan seluruh SurveyJS 2.5.36: matrix, file, validasi/ekspresi kompleks, pilihan dinamis, lokalisasi, dan aturan lain yang belum didukung memblokir seluruh pengiriman. Tidak ada pertanyaan rekaan, jawaban parsial, atau fallback WebView survei. Pengiriman tidak pasti tetap terkunci lintas login ulang sampai status resmi terverifikasi.

Bagian ini menjelaskan source pengembangan, **bukan jaminan seluruh fitur sudah tersedia pada APK terakhir atau berhasil pada akun nyata**. Lihat [Releases](https://github.com/Cliffamr/maganghub-companion/releases) untuk versi APK yang benar dan `docs/TEST-EVIDENCE.md` untuk source SHA dan hasil uji. Unduhan sertifikat, edit identitas/rekening, dan aksi admin tidak ditambahkan tanpa kontrak peserta yang terbukti. Putus tautan lokal berbeda dari logout resmi Monev/SSO.

## Login dan privasi

Login dilakukan pengguna pada halaman HTTPS SIAPKerja di dalam WebView resmi. Callback SSO tidak diganti. Aplikasi tidak membaca kolom password, tidak memasang JavaScript-native bridge, dan tidak mengirim password ke server.

Setelah login, pengguna memilih apakah sesi resmi boleh disimpan **secara lokal** untuk pemeriksaan status dan tindakan form yang dikonfirmasi sendiri. Token disimpan dengan AES/GCM dan kunci AndroidKeyStore. Tidak ada backend penyimpan sesi, telemetri tambahan, data peserta contoh, maupun credential di source/build CI. Backup aplikasi dimatikan.

**Perjalanan sesi:**

| Versi | Perilaku sesi |
|---|---|
| 0.7.1 | Token yang mendekati kedaluwarsa diperbarui lewat endpoint refresh API resmi, setelah persetujuan pengguna sekali. |
| 0.8.0 | Pembaruan proaktif oleh pekerja latar dan satu notifikasi peringatan bila token habis dan tidak dapat diperbarui. |
| 0.8.1 | Kunci Keystore tidak ditimpa saat membaca; alasan kegagalan tercatat; pemulihan otomatis untuk akun yang sama di dashboard resmi setelah persetujuan sekali. |
| 0.8.2 | Token yang ditolak server (401) diperbarui otomatis dari cookie WebView dan permintaan baca diulang sekali; permintaan kirim tidak pernah diulang. |

Bila pembaruan tidak mungkin atau sesi dicabut server, aplikasi meminta masuk ulang; tidak ada login tersembunyi dan tidak ada pembacaan password.

API resmi untuk pengingat: `GET https://monev-api.maganghub.kemnaker.go.id/api/v1/users/me/home` dan `GET /system/time` melalui sesi akun yang sama. Waktu server disimpan bersama titik penghitung monotonik dan identitas boot; cache maksimum 24 jam, tidak ditebak dari jam HP. Jika clock belum valid, alarm deadline belum dijadwalkan. Aplikasi tidak mengakses daftar peserta/admin. Form presensi/laporan dan riwayat dirender native mengikuti web resmi. Pengiriman manual setelah tinjauan dan tombol Kirim; pengiriman terjadwal setelah persetujuan isi/tanggal/jam pada layar Kegiatan & Kirim Otomatis. Lokasi asli HP (GPS, atau Wi-Fi dan seluler bila GPS tidak mendapat sinyal) diambil setelah izin eksplisit; lokasi palsu ditolak. Draf/revisi mengikuti kontrak endpoint resmi. Riwayat memakai periode bulanan yang dimulai dari tanggal awal magang pada profil resmi, termasuk periode lintas bulan; kegagalan atau hasil kirim tidak pasti tidak dianggap sukses dan tidak diulang otomatis.

> [!WARNING]
> **Login WebView, refresh sesi background, dan aturan layanan pihak ketiga harus diverifikasi dengan akun/perangkat pengguna.** Login yang pernah berhasil pada alat audit bukan bukti login aplikasi ini sudah lolos. Provider dapat mengubah atau menolak integrasi; aplikasi harus gagal aman dan meminta login ulang.

### Izin Android

- **Notifikasi:** diperlukan pada Android 13+.
- **Alarm dan pengingat tepat waktu:** special access untuk jadwal 23.29. Jika ditolak, aplikasi memakai fallback dan menjelaskan ketidakpresisiannya.
- **Lokasi:** hanya setelah pengguna memilih Tambahkan lokasi pada form presensi native atau menyetujui permintaan halaman resmi. Kirim otomatis meminta lokasi presisi sepanjang waktu.
- Tidak meminta akses kontak, SMS, seluruh penyimpanan, overlay, atau bypass Jangan Ganggu.

WorkManager dapat ditunda Doze/penghemat baterai; interval 30 menit bukan jaminan tepat detik. Alarm/suara bergantung izin dan pengaturan perangkat. Perangkat mati, force stop, jaringan putus, sesi dicabut, dan kebijakan baterai produsen bisa mencegah pengingat. Buka aplikasi kembali sesudah force stop; periksa izin dan zona waktu sebelum mengandalkan alarm.

## Build

- JDK 17, Gradle 8.11.1, Android SDK 35 / build tools 35.0.0.
- NDK `27.2.12479018`, Rust stable, targets `aarch64-linux-android` dan `x86_64-linux-android`.
- `cargo test --manifest-path rust-core/Cargo.toml --locked`
- Build native `.so` memakai linker NDK API 26 dengan 16 KB page alignment; letakkan di `app/src/main/jniLibs/{arm64-v8a,x86_64}`.
- `gradle testDebugUnitTest lintDebug assembleDebug connectedDebugAndroidTest`
- Workflow `.github/workflows/android.yml` menjalankan host Rust checks, build dua ABI, Android test/lint, emulator smoke, APK signature, dan alignment check. Selalu baca hasil run sebenarnya, bukan README ini.

`ACCEPTANCE.md` berisi batas dan matriks bukti. README menyatakan sasaran dan kontrak, **bukan laporan bahwa semua sudah teruji**.

## Distribusi

APK uji (pre-release `-test`) untuk sideload, bukan release Play Store. Jangan mengunggah ke Play sebelum aturan provider, penandatanganan release, kebijakan exact alarm/foreground service, privasi, dan acceptance perangkat terpenuhi. Repo publik maupun privat tidak boleh berisi password/token, surat pribadi, roster, atau screenshot akun nyata. Sejak 0.6.0 APK ditandatangani kunci tetap (sertifikat SHA-256 `fa27489e5520f95eb4c5864f0eeb1c5db1c4ea8d9c3b9d05646901615fbe379c`), sehingga pembaruan menimpa tanpa uninstall; APK 0.5.x memakai sertifikat berbeda, periksa sebelum upgrade. Uninstall menghapus sesi/pengaturan/template lokal, bukan data resmi MagangHub.

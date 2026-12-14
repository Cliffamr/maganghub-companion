# Pembaruan sesi native: kontrak perbaikan

Keluhan: setelah aplikasi tidak dibuka seharian, native meminta Simpan sesi ulang, sementara halaman SSO masih mengenali akun. Scope hanya auth renewal; tidak mengerjakan glass UI atau mengubah pengiriman bisnis.

## Bukti sumber

LoginActivity menyimpan access token dari sessionStorage dengan refreshCookie kosong. OfficialApi.refresh menolak cookie kosong. ParticipantApi langsung menolak401 tanpa memperbarui token. SessionVault.save menganggap perubahan token sebagai penggantian sesi; fungsi ini tidak cocok dipakai untuk rotasi token akun yang sama.

Public first-party `https://monev.maganghub.kemnaker.go.id/_nuxt/Bdl9iSbj.js`, dibaca tanpa autentikasi: API memakai credentials:include; refresh single-flight `POST /auth/refresh`, hasil `access_token`, preflight JWTexp<=now+60s;401+X-Authentication-Required dapat memicu refresh. Ini bukti kontrak klien, bukan bukti cookie akun pengguna masih berlaku.

## Perilaku minimum

- Gunakan cookie yang dikelola WebView pada URL HTTPS endpoint refresh API resmi saja. Tidak membaca password atau menyalin cookie SSO ke penyimpanan sendiri; tidak menjalankan login tersembunyi. Karena consent lama melarang penggunaan cookie refresh pada native, record lama harus mendapat konfirmasi baru sekali melalui Akun sebelum renewal diaktifkan; token lama tidak dihapus bila dibatalkan. Penyimpanan sesi baru menjelaskan dan meminta persetujuan renewal ini secara eksplisit.
- Perbarui token sebelum membentuk snapshot repository, ketika JWT mendekati habis. Token opaque/tanpa exp tidak ditebak; tetap jalur error aman dan pembaruan dari halaman resmi setelah persetujuan awal.
- Single-flight terpisah dari SESSION_LOCK, tidak menahan lock sesi selama network. Logout/penggantian akun harus menang terhadap hasil refresh yang terlambat.
- Verifikasi token baru pada GET/users/me, peserta dan identitas harus sama. Identitas tersimpan terenkripsi setelah GET profil resmi; legacy hanya dapat diperbarui jika subject JWT lama/baru cocok dan profil kandidat sah. Bila tidak dapat mengikat pemilik, jangan menebak akun; perlukan Simpan sesi sekali untuk migrasi.
- Rotasi compare-and-set mempertahankan generation akun, draf, template, persetujuan/jadwal bertanggal dan notifikasi; tidak dianggap login akun baru. Ganti akun/logout tetap membatalkan generation lama.
- Cookie refresh yang diputar server dikembalikan ke CookieManager setelah guard generation dan verifikasi pemilik; jangan log token/cookie/body pribadi. Jika GET profil gagal sementara, simpan satu kandidat token dan rantai cookie API hanya di memori, terikat generation awal; lanjutkan verifikasi sebelum CAS. Kandidat yang mendekati kedaluwarsa memakai cookie pengganti terbaru untuk refresh berikut, bukan cookie browser lama. Process death pada tahap ini dapat memerlukan membuka sesi resmi sekali lagi. Kegagalan jaringan tidak menghapus token aktif atau menyatakan logout.
- Tidak ada retry POST/PUT/PATCH/DELETE bisnis, tidak ada kirim ulang otomatis karena refresh. Diagnosis check(refreshSession=false) tetap tidak melakukan POSTrefresh.
- API/provider/runtime/clock/role/ownership/consent tidak dilonggarkan. Provider boleh mencabut sesi; tidak menjanjikan login permanen atau sukses HP nyata.

## Tambahan 0.8.0: pembaruan proaktif dan peringatan

- Pekerja latar `SessionHealthWorker` (30 menit, perlu jaringan) berjalan hanya bila ada sesi dan fitur yang bergantung padanya aktif (pengingat, pemantauan review, atau kirim otomatis ARMED). Ia memakai `SessionRenewal` yang sama dengan margin 30 menit; persetujuan, single-flight, verifikasi pemilik dan guard generation tidak berubah. Margin hanya memajukan waktu pembaruan, tidak menebak token opaque.
- Kegagalan awal pada token yang masih sah hanya dicoba lagi pada putaran berikutnya. Peringatan hanya bila token sudah lewat margin standar 60 detik dan pembaruan gagal; maksimal satu notifikasi tiap 6 jam, dihapus saat sesi sehat. Teks tidak menyatakan peserta belum presensi.
- Tidak ada permintaan bisnis (POST/PUT/PATCH/DELETE) dan tidak ada retry dari worker ini.

## Tambahan 0.8.1: sesi hilang dan pemulihan

Keluhan: sesi lokal tampak hilang secara acak ("Masuk ke SIAPKerja lalu pilih Simpan sesi resmi...") padahal SSO tidak meminta login.

- Jalur baca tidak pernah membuat kunci Keystore (`SessionVault`, `AutoSubmitStore`). Kunci hilang pada baca berarti "tidak tersedia", bukan "buat baru": ciphertext lama tidak ditimpa. Kunci dibuat hanya saat menyimpan sesi baru (menggantikan seluruh record) atau, untuk penyimpanan otomatis, saat belum ada data terenkripsi.
- Alasan tercatat sebagai kode saja (`SessionFailureLog`, tanpa token/cookie/isi respons/id akun) untuk dua hal: sesi tak terbaca (kunci hilang, dekripsi gagal, isi tidak valid, diputus pengguna) dan pembaruan token gagal (belum diizinkan, cookie API tidak ada, server menolak dengan status HTTP, token/akun tidak cocok, cookie gagal ditulis, jaringan). Tampil di Akun dan Diagnosis; tidak dikirim ke mana pun.
- Persetujuan pemulihan: setelah pengguna sekali menyimpan sesi (dialog menjelaskan ini) atau mengizinkan pembaruan sesi, aplikasi menyimpan penanda terpisah (flag + tag hash pemilik, tanpa id akun). Saat dashboard resmi dibuka di layar Masuk ke SIAPKerja dan sesi lokal hilang atau tokennya sudah kedaluwarsa, token dari sessionStorage dibaca, `/users/me` diverifikasi sebagai peserta, dan sesi disimpan tanpa dialog **hanya bila akun sama dengan penanda**. Akun lain tetap memakai dialog. Token yang masih sehat tidak pernah diganti; akun sama dengan token kedaluwarsa dirotasi di tempat sehingga draf dan persetujuan bertanggal tidak berpindah generasi.
- Tidak ada login tersembunyi, tidak membaca password, tidak ada permintaan bisnis. Putus tautan/keluar akun mencabut penanda. Pemulihan membutuhkan layar WebView terbuka; tidak berjalan di latar belakang.

## Tambahan 0.8.2: token ditolak padahal belum kedaluwarsa

Keluhan: layar native gagal ("belum terverifikasi") padahal sesi di WebView masih hidup. Diagnosis 0.8.1 menunjukkan sesi lokal ada dan tidak ada pembaruan gagal tercatat, jadi pembaruan tidak pernah dicoba: sebelumnya pembaruan hanya dipicu pra-cek `exp` JWT, sedangkan respons 401 tidak memicunya.

- `SessionRenewal.refreshAfterRejection` memperbarui tanpa pra-cek `exp` bila server menolak token yang sama dengan yang tersimpan (401, atau 403 dengan `X-Authentication-Required`). Alur lain tidak berubah: persetujuan, single-flight, cookie API dari WebView, verifikasi pemilik `/users/me`, guard generasi, cache gagal 5 detik. Bila vault sudah memegang token lebih baru, hanya mengembalikan "coba lagi".
- `RenewingTransport` membungkus repositori baca: **hanya GET**, diulang **sekali** dengan token baru dan hanya bila generasi sesi sama. POST/PUT/PATCH/DELETE (presensi, laporan, survei, logout, pengunduran diri) tidak pernah dibungkus ulang atau diulang. `OfficialApi.check` memakai jalur yang sama.
- Alasan baru `TOKEN_REJECTED` dicatat di slot "renewal" lalu ditimpa alasan yang lebih spesifik bila pembaruan gagal; pesan error layar menambahkan penyebab terakhir (kode saja).
- Belum diverifikasi di perangkat/akun nyata: dasar perubahan adalah analisis kode dan kontrak klien resmi.

## Penerimaan

Focused RED expiry+cookie-present pada native, CASrotation/generation, concurrent singleflight, crossaccount/replacement/logout, Set-Cookie, networkfailure, absencecookie, read-only diagnostics. Lalu satu gate lengkap/regresi/release/upgrade, tanpa APK intermediatepublik. SDK/NDK tetap remote; cadangan disk minimal1GiB. Userdata produksi tidak dipakaifixture.

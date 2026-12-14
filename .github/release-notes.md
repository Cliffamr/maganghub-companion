Perbaikan sesi aplikasi yang tampak hilang padahal WebView masih login, dan error merah palsu di form. Biru first-party, label, ID, rute dan kebijakan kirim tidak berubah. Satu APK final.

## Perubahan

- Sesi ditolak server padahal token belum kedaluwarsa: sebelumnya aplikasi hanya memperbarui token berdasarkan waktu `exp`, sehingga respons 401 tidak memicu apa pun dan layar Beranda/Riwayat gagal "belum terverifikasi". Kini 401 (atau 403 dengan penanda autentikasi) memicu pembaruan token dari WebView dan permintaan baca (GET) diulang satu kali.
- Pengiriman presensi/laporan, survei, logout dan pengunduran diri tidak pernah diulang otomatis.
- Bila pembaruan tetap gagal, pesan dan Diagnosis menyebut penyebab terakhir (kode saja, tanpa token/cookie/data akun).
- Form laporan: kolom wajib yang belum disentuh tidak lagi menjadi merah hanya karena data dimuat ulang atau kolom dinonaktifkan sementara.
- Catatan jujur: akar masalah disimpulkan dari analisis kode dan Diagnosis 0.8.1; belum terbukti di perangkat/akun nyata. Kotak melayang saat menyorot teks adalah lup bawaan Android.

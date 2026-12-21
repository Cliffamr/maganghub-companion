Pembaruan dari dalam aplikasi: cek versi baru dan pasang tanpa membuka GitHub. Label, ID dan kebijakan kirim tidak berubah. Satu APK final.

## Perubahan

- Akun > Pembaruan aplikasi: menampilkan versi terpasang dan tombol "Cek update". Bila ada versi baru, catatan rilisnya tampil dan Anda memilih "Unduh & pasang" atau "Nanti".
- Pilihan "Termasuk pre-release (versi uji)", mati secara bawaan, jadi hanya versi stabil yang ditawarkan.
- Pemeriksaan otomatis sekali sehari. Bila ada versi baru, aplikasi hanya memberi notifikasi (satu kali per versi). Tidak ada unduhan di latar belakang.
- Keamanan: aplikasi hanya mengunduh dari rilis GitHub resmi aplikasi ini. Checksum SHA-256 harus cocok dengan SHA256SUMS rilis yang sama. Nama paket dan tanda tangan juga harus sama dengan aplikasi terpasang, dan versinya harus lebih baru. Android tetap meminta konfirmasi sebelum memasang.
- Pemasangan pertama kali perlu izin Android "Instal aplikasi tak dikenal" untuk Magang Pengingat. Aplikasi membuka halaman pengaturannya bila izin itu belum ada.
- Catatan: pembaruan dari dalam aplikasi baru berlaku mulai 0.20.0. Versi ini sendiri tetap dipasang manual.

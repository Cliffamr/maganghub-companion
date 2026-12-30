Presensi tidak lagi bergantung pada sinyal GPS saja. Satu APK final.

## Lokasi dari Wi-Fi dan seluler

- **Saat GPS tidak mendapat sinyal, misalnya di dalam gedung, aplikasi memakai lokasi HP dari Wi-Fi atau jaringan seluler.** Berlaku untuk form presensi dan kirim otomatis. Sebelumnya laporan tidak terkirim tanpa GPS.
- GPS tetap didahulukan: 6 detik di form, 30 detik saat kirim otomatis.
- **Form menampilkan sumber dan akurasi lokasinya**, misalnya "Dari Wi-Fi atau jaringan seluler, akurasi sekitar 40 m", dan mengulangnya di dialog tinjauan sebelum dikirim.
- Titik yang kasar (lebih dari 200 m) hanya dipakai bila sampai akhir pencarian tidak ada yang lebih tepat, dan di form diberi peringatan.
- Hasil kirim otomatis menyebut lokasinya diambil dari mana.
- Diagnosis menampilkan apakah lokasi Wi-Fi/seluler aktif.

## Yang tetap dijaga

- Lokasi palsu (mock) ditolak. Bila terdeteksi, lokasi Wi-Fi dan seluler juga tidak dipakai.
- Tanpa lokasi, laporan Hadir tidak dikirim.
- Izin yang diminta tidak bertambah; lokasi presisi tetap diperlukan.
- Lokasi Wi-Fi dan seluler bisa kurang tepat dibanding GPS. Periksa akurasinya sebelum mengirim.

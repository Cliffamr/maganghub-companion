Perbaikan jam server: aplikasi kembali membaca waktu resmi MagangHub. Tampilan, label dan kebijakan kirim tidak berubah. Satu APK final.

## Perubahan

- Server MagangHub tidak lagi mengirim keterangan zona waktu bersama jamnya. Versi lama menolak jam itu, sehingga muncul "Waktu lokasi magang belum tersinkron", "Status laporan belum dapat dimuat" dan "Ringkasan belum dapat diverifikasi", form laporan terblokir, serta alarm 23.29 dan kirim otomatis tidak terjadwal.
- Aplikasi sekarang hanya memakai jam dari server. Zona WIB/WITA/WIT tetap diambil dari lokasi magang di profil resmi, bukan dari HP. Jam yang rusak atau lokasi magang yang tidak dikenal tetap ditolak.
- Setelah memperbarui, buka aplikasi sekali agar jam tersinkron. Jadwal kirim otomatis yang sempat dibatalkan harus dibuat ulang.

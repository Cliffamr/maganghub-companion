# Priority pack 0.6 — acceptance contract

Rilis terakhir yang sudah diterbitkan adalah 0.5.3-test. Dokumen ini bukan pernyataan bahwa 0.6 sudah lulus atau tersedia.

## Signing dan migrasi instalasi

- APK release memakai kunci tetap, bukan kunci debug acak per runner. Build release tanpa kredensial harus gagal, tidak boleh fallback ke debug signer.
- Kunci privat hanya di direktori kredensial operator dan GitHub Actions secrets. Tidak masuk Git/artifact/catatan publik. Fingerprint sertifikat publik boleh dicatat.
- CI harus mengganti APK melalui `adb install -r`, lalu benar-benar menguji APK non-debuggable. Template, preferensi dan sesi fixture terenkripsi harus bertahan; tidak cukup membandingkan sertifikat.
- Kunci tetap baru tidak dapat mengubah tanda tangan 0.5.x yang telah terpasang. Pembaruan langsung dari signer lama mungkin ditolak Android. Jangan uninstall sebelum menyelamatkan template/data lokal penting. Laporan resmi tetap di server, bukan penyimpanan lokal.

## Backup template

- Pilih berkas melalui SAF Android, tanpa izin seluruh penyimpanan.
- Export hanya nama/isi template; berkas JSON berisi teks laporan pribadi, sehingga ada peringatan privasi eksplisit. Bukan backup kredensial atau sinkronisasi cloud.
- Import dibatasi ukuran/jumlah/panjang, divalidasi seluruhnya sebelum satu tulis terenkripsi, ditinjau dan dikonfirmasi. Jangan menimpa template lama atau mengubah jadwal aktif.
- Token/cookie/profil/GPS/jadwal/persetujuan kirim tidak boleh diimpor, diekspor atau diaktifkan dari backup.

## Draf lokal

- Teks parsial disimpan terenkripsi dan dibatasi. Terikat pemilik resmi dan tanggal; tidak tampil untuk akun lain.
- Pemulihan hanya setelah pembacaan resmi terbaru memastikan editor masih boleh diubah dan pengguna memilih Pulihkan. Jangan menimpa laporan resmi dengan draf lokal otomatis.
- Checkbox persetujuan dan lokasi GPS tidak dipulihkan. Tidak boleh otomatis mengirim atau mengaktifkan jadwal.
- Draf dibuang setelah keberhasilan pengiriman yang terkonfirmasi, bukan hasil ambigu. Logout mencabut sesi/jadwal dan draf pribadi; template lokal tetap dipertahankan.

## Diagnosis

- Status sesi bukan bukti akun tervalidasi. Data belum diketahui ditampilkan belum diketahui.
- Hanya field allowlist aman: versi, status HTTP, ketersediaan waktu/zona penempatan, izin dan konfigurasi perangkat.
- Salin diagnosis tidak boleh membawa token/cookie, identitas, koordinat, isi laporan, raw respons atau pesan server mentah.
- Membuka halaman tidak memanggil API. Pemeriksaan server eksplisit hanya GET, tanpa refresh-token POST atau transaksi kehadiran.

## Gerbang rilis

Tes fitur terfokus tidak menggantikan full gate pada satu SHA gabungan. Catat RED/GREEN, hitungan XML aktual, lint, JNI/signature/alignment, uji upgrade release dan readback aset publik. QA hanya fixture; tidak mengirim presensi, pengunduran diri, survei atau logout produksi. SSO/GPS fisik/OEM dan penerimaan akun nyata tetap butuh perangkat pengguna.

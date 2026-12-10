# Status fitur peserta — source 0.5

Inventaris `PARITY-PARTICIPANT-INVENTORY.md` merekam baseline `540097f`, bukan status implementasi saat ini. Kontrak rinci tetap berada pada dokumen `PARITY-*`; bukti eksekusi dan SHA ada di `TEST-EVIDENCE.md`. **Source, tes emulator, rilis APK dan penerimaan akun nyata berbeda.**

## Implementasi native tersedia

- Beranda: lifecycle aktif/belum mulai/nonaktif, alasan, libur, status laporan, retry eksplisit, survei wajib, jumlah revisi/pending dan tanggal revisi tertua. Waktu/kewajiban mengikuti server serta zona penempatan; status tidak diketahui bukan izin mengirim.
- Peringatan/pengawasan: data own, dismissal lokal per akun/fingerprint/periode; pengawasan tidak mengubah eligibility. Pengumuman: feed native, severity, baru/sudah dibaca berdasarkan visibility; isi berubah menjadi baru lagi.
- Riwayat/presensi: kalender periode/status, jadwal libur posisi, detail baca-saja, form/revisi native, izin dan GPS asli; validasi dan guard duplikasi/sesi dipertahankan. Template/jadwal lokal hanya untuk tanggal yang disetujui.
- Perkembangan: hub empat menu; Kurikulum dan fokus per periode; Evaluasi Bulanan/aspek/komentar dan predikat akhir; Uang Saku kesiapan/rincian hari/status pengajuan/rekening tersamarkan. Modul baca-saja tidak memberikan aksi mentor/admin kepada peserta.
- Akun: identitas, telepon/email opsional, perusahaan/posisi/lokasi/periode, badge/lifecycle dan avatar inisial; baca informasi akun nonaktif tetap tersedia.
- Panduan: topik/pencarian/navigasi/highlight, gambar zoom dan PDF peserta offline. Pengunduran diri: status sendiri, kategori/alasan/tanggal/surat, tinjauan/konfirmasi eksplisit, ketidakpastian persisten dan status pembatalan baca-saja. QA tidak mengirim pengajuan nyata.
- Logout: aksi native terpisah dari putus tautan lokal, konfirmasi, POST sekali, penjagaan sesi pengganti, pembersihan lokal dan kelanjutan SSO resmi eksplisit. Hasil operasi dipertahankan saat rotasi; tidak otomatis mencoba ulang setelah process death. Pencabutan JWT server belum diverifikasi.

## Parsial / tidak identik dengan web

- Survei: daftar/detail/status dan formulir native untuk subset schema resmi berversi. Text/comment/radio/dropdown/checkbox/rating/boolean serta panel/pages dan kondisi terbatas didukung; schema lain memblokir seluruh pengiriman. Bukan kompatibilitas penuh SurveyJS2.5.36. Tidak ada form rekaan, kirim parsial atau fallback WebView survei.
- Foto profil remote belum diambil; avatar inisial dipakai. Tipografi/ikon/spacing native mengikuti referensi, bukan klaim pixel-identical.
- Notifikasi review/pengumuman memakai polling sekitar30menit, bukan Web Push/FCM real-time. Izin, jaringan, Doze dan OEM dapat menunda/menghalangi hasil.
- PDF: outline internal dan penyimpanan melalui pemilih sistem belum seluruhnya diuji otomatis. Target minimum API26; bukti emulator utama API35, bukan matriks semua perangkat/versi.

## Tidak ditambahkan tanpa bukti hak peserta

Persetujuan mentor, pengajuan pembayaran, keputusan operator, pembatalan resign sebagai mutasi peserta, roster/admin, edit identitas/rekening serta endpoint unduh sertifikat rekaan. Predikat evaluasi akhir bukan file sertifikat.

## Gate tersisa

SSO pada akun pengguna, GPS fisik, penerimaan endpoint atas pengiriman nyata dan background OEM memerlukan penerimaan pengguna yang terpisah. Tidak ada mutasi produksi selama QA. Semua screenshot fixture diberi label; bukan bukti data akun. Rilis uji lama dipertahankan; APK baru hanya diterbitkan setelah gate gabungan SHA yang sama lulus dan asset dibaca ulang.

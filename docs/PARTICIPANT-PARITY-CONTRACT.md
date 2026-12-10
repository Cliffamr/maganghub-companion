# Paritas fitur peserta Monev — kontrak implementasi

Permintaan: semua fitur asli yang tersedia untuk **akun peserta** di Monev MagangHub, bukan hak mentor/operator/PPK/supervisi. Scope berasal dari halaman/caller first-party, bukan seluruh prefix service. API dan halaman resmi tetap sumber kebenaran; tidak ada backend akun/database peserta duplikat. Repo sudah publik: fixture hanya sintetis, tidak ada sesi/roster/identitas nyata pada source, log, screenshot atau dokumen.

## Gates

- Setiap fitur memiliki jalur UI native yang benar-benar memuat data akun sendiri. Tidak selesai dengan menu kosong, data seed atau launcher WebView. Hosted SSO tetap resmi; survei eksternal asli, bila memang begitu kontraknya, bukan form palsu pengganti.
- Ambil identitas dari `/users/me`; role harus `peserta`. Periode, company/placement, program dan ID lain berasal dari profil/hasil GET resmi. Tidak menerima participant_id bebas dari Intent/UI untuk query atau mutasi. Validasi ownership pada respons yang memuat owner.
- Semua jaringan di executor, bukan main thread. Bound HTTPS host, batas respons, pagination lengkap atau tampil error tidak diketahui, jangan ubah error menjadi kosong/sukses. Jangan memulai mutasi dari onCreate/onResume/render/worker/poll.
- Hasil UI terikat credential dan generasi sesi; logout/pergantian akun tidak boleh memperlihatkan atau mengirim data akun sebelumnya. Data sensitif tidak ditulis ke log ataupun notifikasi. Jangan mendorong kredensial ke download URL yang berbeda host.
- Aksi peserta yang memang tersedia (survei/pengajuan/pengunduran diri/pembatalan) membutuhkan prasyarat asli, tinjauan, persetujuan eksplisit dan penguncian double tap. Tidak mengisi otomatis, tidak menyimpulkan izin dari tombol terlihat. Hasil ambiguous sesudah dispatch tidak boleh ditandai pasti belum terkirim atau diretry buta; lakukan GET readback bila kontraknya mendukung.
- Unggah/dokumen hanya melalui kontrak sah. Picker sistem, batas file, MIME/ukuran/nama divalidasi, consent dan konfirmasi dampak. Tidak mengunggah file atau mengajukan pengunduran diri saat QA.
- Attendance manual, GPS asli, server instant + zona penempatan, jadwal satu tanggal yang disetujui, dedupe dan perlindungan template yang ada tetap dipertahankan. Perubahan detail libur setelah0.4 ikut integrasi.

## Inventaris wajib

1. Kurikulum + fokus pembelajaran tiap periode: role peserta baca; tidak memberi editor mentor.
2. Evaluasi bulanan dan hasil akhir yang tersedia: periode, status, nilai, feedback; tidak memberi aksi penilaian mentor.
3. Uang saku: periode, status/rincian, readiness dan riwayat dari caller peserta. Hasil tracing aktual: preview/pengajuan milik mentor; peserta tidak diberi tombol mutasi pengajuan.
4. Survei: daftar/detail/availability/status; respons mengikuti schema versi resmi. Pengguna memilih **seluruh formulir native, tanpa WebView/browser survei**. Renderer native hanya boleh mengirim schema yang didukung lengkap; tipe, validator atau kondisi tak didukung harus memblokir pengiriman dengan penjelasan. Subset schema bukan klaim paritas seluruh SurveyJS.
5. Beranda: informasi akun/hari ini, pengumuman resmi, peringatan ketidakhadiran serta detail yang tersedia.
6. Akun: profil, penempatan, informasi program/mentor/perusahaan dan dokumen/sertifikat bila ada first-party route peserta. Jangan mengarang endpoint atau fitur yang tidak ada.
7. Pengunduran diri: status, lampiran dan pengajuan eksplisit milik peserta. Pembatalan **hanya baca** pada peserta; mentor meminta dan operator memutuskan. Tidak ada tombol mutasi cancellation/decision peserta.
8. Presensi/riwayat/revisi/libur: pertahankan alur yang ada, tambah gap resmi bila ditemukan, bukan membuka backdate/approval mentor.
9. Navigasi Perkembangan/Akun, loading/kosong/error/unauthenticated, aksesibilitas dan footer tidak resmi konsisten.

Dokumen PARITY-* menyimpan bukti file/offset, kontrak dan matriks per fitur. Kategori yang tidak ditemukan pada UI peserta dicatat **tidak tersedia**, bukan dibuat berdasarkan dugaan.

## Verifikasi dan rilis

Tes kontrak transport/policy sebelum implementasi, RED assertion domain bukan compile error; focused GREEN + full regression source exact. Instrumentation Activities asli tanpa credential hidup atau mutasi bisnis; screenshot fixture diperiksa, batas visual dibanding reference dilaporkan. Build JVM/lint/Android/Rust di GitHub Actions; tidak memasang SDK kedua pada VPS. Reserve storage1GiB, database/storage/backup bukan target cleanup.

Rilis baru hanya setelah seluruh kriteria terpetakan dan statusnya jujur. Cantumkan fitur implemented/partial/blocked, hasil tes aktual, batas GPS/SSO/provider/runtime, checksum/signing/upgrade loss. Pertahankan semua rilis lama dan source history. Baca ulang rilis/assets exact dan unduh APK publik untuk checksum/readback sebelum mengklaim upload selesai.

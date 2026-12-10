# Inventaris paritas Monev — ROLE PESERTA

## Lingkup dan tingkat pembuktian

- Baseline Android `540097f`; working tree bersih saat mulai. Audit **statis, read-only**; hanya dokumen ini ditulis. Tidak menjalankan aplikasi/tes/API/login/unggahan/mutasi bisnis/commit/push.
- Sumber: `/root/.local/share/maganghub-api-audit/19f96894790078df7b8415efba6d67f22da17a6d-production/source-snapshot/`; graph `../frontend-routes.json`. Graph memuat seluruh peran, bukan grant akses peserta. Snapshot membuktikan kontrak **klien**, bukan otorisasi/validasi backend atau keberhasilan runtime.
- Notasi `S:file.js@N`: offset karakter 0-based pada teks snapshot UTF-8, bukan byte/baris. `N:File.kt:Lx–Ly`: baris 1-based dalam `app/src/main/java/dev/kalane/maganghub/`. Offset juga dapat menunjuk awal blok pemilik; rentang diterangkan bila perlu. API relatif terhadap `/api/v1`.
- Status **ADA-STATIS**: jalur aktif ditemukan, belum dieksekusi; **PARSIAL**: sebagian alur/UI ada; **BELUM**: jalur native baseline tidak ditemukan; **BUKAN-PESERTA**: memang bukan hak peserta; **TIDAK-TERBUKTI**: tidak ditemukan dalam snapshot, jangan mengarang; **DELEGASI**: dicatat untuk audit rinci anak lain, bukan dianggap selesai.
- Tidak ada data akun, ID nyata, token, roster, respons produksi, atau surat pribadi dalam dokumen ini.

**Kesimpulan:** baseline belum setara seluruh fitur peserta. Gap utama: pengumuman in-app, warnings/pengawasan, Akun/penempatan lengkap, pengunduran diri dan status pembatalan, panduan, Perkembangan. Presensi, template, jadwal otomatis, kalender native dan perbaikan libur sesudah 0.4 wajib dipertahankan.

## 1. Seluruh entry peserta dan batas route

Bukti menu/gate: `S:BOoHkZ2e.js@51261` (`Wo.peserta`), `@53384` (`isAllowed`); shell `S:BWVb7Dpn.js@3026`. Home memilih komponen berdasarkan `user_type` di bagian akhir `BLKXYcJU.js`.

| Route/entry | Perilaku asli | Status native baseline | Bukti |
|---|---|---|---|
| `/dashboard` | Beranda peserta, bukan mentor/operator | PARSIAL | `ByMBO-6u.js`; `N:MainActivity.kt:L151–234` |
| `/dashboard/riwayat` | Kalender/detail/form/revisi own | ADA-STATIS; pertahankan | `C4c648rq.js`; `N:HistoryActivity.kt:L24–95,L195–225`; `N:AttendanceActivity.kt:L327–430` |
| `/dashboard/evaluasi` | Hub empat kartu Perkembangan | BELUM hub asli | `BugOlWwL.js`; `N:MainActivity.kt:L339–347` hanya riwayat/laporan hari ini |
| `/dashboard/kurikulum` | Kurikulum/fokus pembelajaran per periode | DELEGASI; BELUM baseline | graph `R1hYv2tP.js`; `CPWxqkZn.js` |
| `/dashboard/rapor-bulanan` | Evaluasi bulanan dan predikat akhir | DELEGASI; BELUM baseline | graph `CfGHV3ea.js`; `DnNsAbCe.js` |
| `/dashboard/uang-saku` | Baca kesiapan/pengajuan own | DELEGASI; BELUM baseline | `CjJDVQqq.js`; `C5nVuSE5.js` |
| `/dashboard/survey` | Survei sesuai jadwal/kelayakan | DELEGASI; formulir BELUM, gate presensi ada | `BRO8DOYp.js`; `N:AttendanceRepository.kt:L135–141` |
| `/dashboard/profil` | Identitas/penempatan/resign/panduan/notifikasi/keluar | PARSIAL | `B_BCN9w1.js`; `N:MainActivity.kt:L314–336` |
| `/dashboard/panduan` | Diizinkan eksplisit untuk peserta | BELUM | gate `BOoHkZ2e.js@53384`; `zLLOm7f9.js` |
| `/dashboard/pengumuman` | Manajemen, **bukan** halaman baca peserta | BUKAN-PESERTA | `Ba4sbHll.js` Management; tidak masuk allowlist peserta |
| `/dashboard/pembatalan-pengunduran-diri` | Antrean keputusan operator saja | BUKAN-PESERTA | gate `BOoHkZ2e.js@53384`; `xegZYk2Z.js` |
| `/dashboard/peserta`, `/dashboard/persetujuan`, `/dashboard/pembayaran/**`, `/dashboard/pengaturan/**`, `/dashboard/umk` | Tidak masuk allowlist peserta | BUKAN-PESERTA; jangan salin roster/admin | graph + gate yang sama |
| `/login`, callback SSO, `/logout`, `/logged-out`, `/login-error`, `/forbidden` | Lifecycle sesi/error bersama | PARSIAL | `DYUtPvyB.js`, `Bdl9iSbj.js`, `jQ4gFoIu.js`; native LoginActivity |
| `/` | Entry login/redirect, bukan menu tambahan | ADA-STATIS melalui login resmi | graph `CaVVOtC4.js`; `N:LoginActivity.kt:L63` |

Empat menu asli: Beranda/Riwayat/Perkembangan/Akun. Pengingat adalah tambahan pendamping, bukan pengganti fitur asli. Keberadaan service bersama bukan hak menjalankan aksinya.

## 2. Request own dan field Home/profil

| Request tepat | Query/body | Field respons yang dipakai klien | Bukti |
|---|---|---|---|
| `GET /users/me` | Tidak ada | `data.id,user_type,name,photo_url,email,phone_number` fallback `phone`; `internship_company,job_role,internship_location_regency_name,internship_start_date,internship_end_date,internship_location_province_code`; Home fallback `company`; `participant_status.active_internship,reason,effective_at`; `supervision.under_supervision` | request `S:DYUtPvyB.js@1791`; display `S:B_BCN9w1.js@4311,@13575,@13841`; `S:ByMBO-6u.js@4640,@9003`; `BRLUDiND.js@557` |
| `GET /users/me/home` | Tidak ada | `data.date,has_attendance,is_scheduled_off_day,is_holiday`; `holiday.name` opsional | `S:ByMBO-6u.js@7460`; resign context `S:B_BCN9w1.js@3074` |
| `GET /system/time` | Tidak ada | Waktu server, konversi zona provinsi penempatan; bukan jam HP | `CHeyQD39.js`; `S:BWVb7Dpn.js@3093`; `N:AttendanceRepository.kt:L422–441` |
| `GET /participant-absence-warnings/me` | Tidak ada | `data[]`; item `id,rule,period_start,period_end,absent_days` | `S:ByMBO-6u.js@1773,@2520,@8475` |
| `GET /users/announcements` | Home `{page:1,limit:100}`; wrapper query object | `data[]`; item `id,title,content,type,enabled,created_at`; envelope `page,page_size,total,limit` | `S:ByMBO-6u.js@3319,@8596`; `S:CFuaJeAE.js@1329` |

`participant_id` own harus berasal `/users/me.id`, bukan input bebas/deep link. `program_participant_id` untuk nilai akhir bukan alias `id`. Jangan dump semua JSON sebagai “profil lengkap”; field sensitif yang tidak digunakan UI asli bukan tuntutan paritas.

### Matriks kriteria Home

| ID | Kriteria/gate/aksi asli | Status baseline | Bukti asli; native |
|---|---|---|---|
| H01 | Salam/perusahaan/foto/fallback avatar | PARSIAL: nama/perusahaan/inisial ada, foto belum | `ByMBO-6u.js` header; `DfNpO5kq.js` HomeHeader; `MainActivity.kt:L151–164` |
| H02 | Tanggal Home/server, periode magang, zona server | ADA-STATIS | `ByMBO-6u.js@3070`; `MainActivity.kt:L180–185,L369–381`; `AttendanceRepository.kt:L422–441` |
| H03 | ACTIVE/UPCOMING/INACTIVE; label Mengundurkan diri/Diberhentikan; pesan WITHDRAWAL/DROPOUT/TERMINATED/ABSENCE_DEACTIVATION, effective_at untuk TERMINATED | PARSIAL: Home hanya chip boolean, gate presensi sudah ada | `BRLUDiND.js@557,@921`; `ByMBO-6u.js@4640`; `MainActivity.kt:L188–192,L375–383`; `AttendancePolicy.kt:L64–73` |
| H04 | Notice **Anda sedang dalam pengawasan** jika `supervision.under_supervision`; tidak memblokir presensi | BELUM | `DfNpO5kq.js@8543`; `ByMBO-6u.js@9003` |
| H05 | Loading/error/retry/off-day/filled/empty; holiday.name bila ada; tombol pengisian tidak muncul pada libur/nonaktif | PARSIAL: status dasar ada, tombol Home tetap dibuat; nama/alasan belum lengkap | `ByMBO-6u.js@4640–7686`; `MainActivity.kt:L199–207,L375–383` |
| H06 | Survei wajib: CTA **Isi Survei Akhir Program** ke `/dashboard/survey` | PARSIAL: repository/form memblokir, Home belum CTA | `Cx59KQA1.js`; `ByMBO-6u.js@5130`; `AttendanceRepository.kt:L135–141`; `AttendanceActivity.kt:L380–409` |
| H07 | CTA today ke history `action=today,date=<Home.date>,view=detail` jika filled selainnya form; error berarti retry | PARSIAL: native membuka AttendanceActivity, detail ada | `ByMBO-6u.js@8279`; `MainActivity.kt:L204–207,L382`; `AttendanceActivity.kt:L370–372` |
| H08 | Informasi Aktivitas: jumlah NEEDS_REVISION, revisi tertua; jumlah tanggal pending mentor tanpa tanggal revisi; pending tidak perlu aksi | PARSIAL: monitor ada, agregat/CTA Home belum | `ByMBO-6u.js@5130–5900,@7686`; `ReviewMonitorRepository.kt:L63–87`; `MainActivity.kt:L220–222` |
| H09 | CTA revisi `/dashboard/riwayat?action=revision&date=<own>&view=form`; pending ke riwayat | PARSIAL: revisi native ada, kartu Home belum | blok Ue sebelum `ByMBO-6u.js@8279`; `AttendanceActivity.kt:L388–409` |
| H10 | Batas 23.59 zona penempatan; hide kewajiban pada libur/nonaktif | PARSIAL: jam ada, visibility belum sama | akhir `ByMBO-6u.js`; `MainActivity.kt:L210–216,L381` |
| H11 | Izin 3 hari dibayar/periode; berikutnya tidak dibayar tetapi bukan warning; hanya aktif; dismissal per periode | PARSIAL: teks ada bila profile != null, tanpa gate aktif/dismissal/periode | `ByMBO-6u.js@2267,@4228`; `MainActivity.kt:L167–173` |
| H12 | Warning own, rule aktif periode, dismiss per akun/fingerprint, tampil lagi jika berubah | BELUM | `ByMBO-6u.js@1773–4228,@8475` |
| H13 | Pengumuman own: total/belum dibaca/severity/dialog/read-state | PARSIAL: polling notifikasi ada, feed Home belum | `DfNpO5kq.js@4046`; `ReviewMonitorRepository.kt:L89–102`; `ReviewNotifications.kt` |
| H14 | Gagal load tidak mengaku sukses/kosong; retry jelas | PARSIAL; belum diuji runtime | `ByMBO-6u.js@7460`; `MainActivity.kt:L350–365`; `OfficialApi.kt:L31–62` |

H08 request asli: `GET /attendances?participant_id=<me.id>&start_date=<start>&end_date=<min(serverDate,end)>&limit=500`; `GET /daily-logs?participant_id=<me.id>&date=<awal-bulan>&limit=100` tiap bulan rentang. `S:ByMBO-6u.js@7686`. Membuka Home tidak mengirim/revisi bisnis.

## 3. Pengumuman, warning, pengawasan

### Pengumuman (PARSIAL)

- Endpoint peserta `GET /users/announcements`, bukan `/announcements` manajemen. Home filter enabled, sort created_at menurun. `ERROR`/`WARNING`/lainnya menjadi error/warning/info. Judul blank fallback `Pengumuman`; isi teks, bukan HTML aktif. `S:ByMBO-6u.js@3319`; `S:DfNpO5kq.js@1258`.
- Banner hitungan total dan baru, tombol/dialog Pengumuman, semua item judul/isi/severity, tutup. Tidak ada reply/ack API. `S:DfNpO5kq.js@4046`.
- Seen lokal `announcement-seen:<userId>`, key item `announcement:<id>`, fingerprint `JSON.stringify([title,content,type])`; hanya ketika dialog terbuka dan visibility >=50% via IntersectionObserver. Isi berubah menjadi baru lagi. `S:DfNpO5kq.js@1695,@4489`. Android meniru maknanya, bukan browser API.
- Wrapper `GET /announcements` query opaque, `GET /announcements/{id}` (`CFuaJeAE.js@471,@707`) tidak dipakai Home peserta. POST/PUT/DELETE announcement **BUKAN-PESERTA**.
- Native `ReviewMonitorRepository.kt:L89–102` sudah own endpoint/pagination/fingerprint; belum feed. `MainActivity.kt:L249–280` menyatakan polling 30 menit, bukan real-time push; pertahankan kejujuran tersebut.

### Warning/pengawasan (BELUM)

- Home rule `CONSECUTIVE_ABSENCE`, `MONTHLY_ABSENCE`; filter `period_start <= today <= period_end`, item pertama per rule sesuai respons, urutan rule tetap. Isi `absent_days`, batas 5 berturut-turut/10 per periode. `S:ByMBO-6u.js@1773,@2520`. Jangan menghitung/mengubah status kepesertaan sendiri.
- Panduan warning mulai 3 hari kerja berturut-turut atau 7 dalam periode; libur/izin bukan penghitung. `S:zLLOm7f9.js@13203`. Kebijakan tampilan bukan izin mutasi status.
- Dismissal `participant-home-dismissals:<me.id>`; fingerprint `[id,period_start,period_end,absent_days]`; leave-policy `[currentPeriod.start,currentPeriod.end,policyText]`, per akun. Blok sebelum `S:ByMBO-6u.js@4228`.
- `GET /participants/{participant_id}/absence-warnings` dipakai workspace mentor/operator, kartu rinci juga memakai issued_at/absent_dates; **bukan endpoint Home peserta** (`S:DGE5R2sG.js@3303`). Jangan memuat roster untuk warning own.
- `supervision.under_supervision` notice terpisah, tidak mengubah eligibility. Peserta tidak membuat/menghapus supervision/termination proposal.

## 4. Akun, profil lengkap, edit

| ID | Kriteria | Status baseline | Bukti |
|---|---|---|---|
| A01 | Akun Peserta, foto/fallback, nama, badge Peserta Magang | PARSIAL: nama ada, logo bukan foto; badge belum | `S:B_BCN9w1.js@12290,@13575`; `N:MainActivity.kt:L314–320` |
| A02 | Email opsional; phone_number fallback phone | PARSIAL: email ada, telepon belum | `S:B_BCN9w1.js@13734,@13841`; `N:MainActivity.kt:L321` |
| A03 | Perusahaan=internship_company, Posisi=job_role, Lokasi Posisi=internship_location_regency_name, Periode start/end, lifecycle chip | BELUM di Akun | `S:B_BCN9w1.js@3900–4654`; `N:MainActivity.kt:L314–336` |
| A04 | Akun nonaktif tetap baca informasi/status/resign | PARSIAL: profile fetch ada, display belum lengkap | `S:B_BCN9w1.js@12290`; `N:AttendanceRepository.kt:L187–191` |
| A05 | Edit profil/foto/telepon/email/password | TIDAK-TERBUKTI fitur asli peserta; jangan invent endpoint | Account tidak punya form edit; AST tidak punya POST/PUT/PATCH own-profile |
| A06 | Halaman profil lengkap/CV/identitas tambahan terpisah | TIDAK-TERBUKTI; kelengkapan A01–A04, bukan JSON dump | Tidak ada route profil lain; AccountProfile staf bukan ParticipantAccount |
| A07 | Panduan Pengguna | BELUM | `S:B_BCN9w1.js@14373`; `zLLOm7f9.js` |
| A08 | Notifikasi perangkat opt-in/off, permission/server unavailable/error | PARSIAL/beda transport: native polling ada | `S:B_BCN9w1.js@10357`; `BmYVr4cj.js`; `N:MainActivity.kt:L249–280` |
| A09 | Keluar konfirmasi, logout resmi/SSO, logged-out tanpa kembali dashboard | PARSIAL/KONFLIK: Putus tautan hanya lokal | `S:B_BCN9w1.js@14696`; `jQ4gFoIu.js`; `N:MainActivity.kt:L330–335`; `OfficialApi.kt:L68–121` |

AccountProfile non-peserta menampilkan company/institution/role; jangan menyalin form/menu staf ke peserta. Perubahan identitas SIAPkerja tidak terbukti ditawarkan Monev peserta.

## 5. Pengunduran diri — berisiko tinggi, **TIDAK BOLEH AUTORUN**

Route pemilik `/dashboard/profil`, ParticipantAccount `S:B_BCN9w1.js@1279`. Seluruh flow resign native baseline **BELUM**.

### Request tepat

| Langkah | Request | Query/body | Respons dipakai | Bukti |
|---|---|---|---|---|
| Status own | `GET /resignations/current` | Tidak ada | data/object/item pertama array; wrapper menerima nested data/items/resignations array; null kosong | `S:T2uViDoA.js@1678` |
| Tanggal | `GET /users/me/home` | Tidak ada | data.date, has_attendance | `S:B_BCN9w1.js@3074` |
| Upload setelah konfirmasi | `POST /files` | Multipart `file` pilihan pengguna, `type=RESIGNATION_LETTER` | data.id untuk langkah create | `S:D4d-ouqK.js@221`; POST @345 |
| Create setelah upload | `POST /resignations` | JSON `{category,reason,effective_date,letter_file_id}`; bukan supporting_document/participant_id/status buatan | current resignation dinormalisasi | `S:T2uViDoA.js@2324`; POST @2427 |
| Surat own | `GET /resignations/{own-current.id}/letter` | Tidak ada | data.url; web `_blank`, noopener,noreferrer | `S:D4d-ouqK.js@665`; T2uViDoA.js openResignationLetter |
| Refresh | `GET /users/me`; native perlu read-back current hasil | Tidak ada | lifecycle/server result terbaru | `S:B_BCN9w1.js` ze setelah @3390 memanggil loadUser(true) |

Kategori exact (`S:T2uViDoA.js@161`): `HIRED_BY_INTERNSHIP_COMPANY`, `EMPLOYED_BY_OTHER_COMPANY`, `CONTINUING_EDUCATION`, `OTHER_COMMITMENTS`, `INTERNSHIP_COMPANY_ISSUE`, `LOCATION_OR_ACCESS_ISSUE`, `HEALTH_ISSUE`, `PERSONAL_OR_FAMILY_ISSUE`, `FORCE_MAJEURE`, `OTHER`.

| ID | Kriteria/gate | Status baseline | Bukti |
|---|---|---|---|
| R01 | Fetch own status saat Akun dibuka, loading/error nyata, surat hanya tap | BELUM | B_BCN9w1.js@1279,@3900; T2uViDoA.js@1678 |
| R02 | Kartu hanya peserta aktif atau ada current resignation | BELUM | B_BCN9w1.js@2105,@4654; BRLUDiND.js@557 |
| R03 | `je=current && status bukan REJECTED/CANCELLED`; form baru hanya !je; jangan duplikasi SUBMITTED/EFFECTIVE/DRAFT | BELUM | B_BCN9w1.js@2420–2541 |
| R04 | Kategori wajib, reason min 20 karakter, UI maxlength 1000, surat wajib | BELUM | B_BCN9w1.js@1837,@6326 |
| R05 | Min effective_date=Home.date fallback serverDate; jika has_attendance tambah satu hari; alasan minimum dijelaskan | BELUM | B_BCN9w1.js@1900–2105,@2880 |
| R06 | Surat bertanda tangan PDF/JPG/JPEG/PNG; panduan maksimum **50 MiB** | BELUM; ukuran dari panduan, rule ukuran eksplisit form tidak ditemukan | B_BCN9w1.js@6845; zLLOm7f9.js@20262 |
| R07 | Batal form reset field/validation/tutup, **bukan** cancellation resignation | BELUM | B_BCN9w1.js blok Be/Ve sebelum @3900 |
| R08 | Kirim Pengajuan validasi lalu dialog **Yakin ingin mengundurkan diri?**, **Ya, Kirim Pengajuan** | BELUM | B_BCN9w1.js@7713 |
| R09 | Dialog menjelaskan setelah efektif tidak dapat lanjut program/ikut batch berikut; tidak auto-accept | BELUM | B_BCN9w1.js@7713 |
| R10 | Upload/create hanya konfirmasi eksplisit; loading/anti double-submit; error tidak dianggap sukses | BELUM | B_BCN9w1.js blok ze @3390; T2uViDoA.js@2324 |
| R11 | Ringkasan kategori/reason/effective_date/waktu diajukan/status; lihat surat | BELUM | B5hsieTz.js@590; B_BCN9w1.js@4654 |
| R12 | DRAFT/SUBMITTED/EFFECTIVE/CANCELLED; REJECTED bila server kirim; effective_date <= tanggal konteks membuat EFFECTIVE kecuali status REJECTED/CANCELLED/EFFECTIVE final | BELUM | T2uViDoA.js@3169,@3649 |
| R13 | Setelah efektif blok aktivitas baru, riwayat tetap baca | PARSIAL: policy WITHDRAWAL sudah ada | AttendancePolicy.kt:L64–73; AttendanceRepository.kt:L195–260 |
| R14 | Timeout bukan izin auto-retry; baca current sebelum retry, jangan upload ulang diam-diam | BELUM flow baru; guard wajib implementasi | Snapshot tidak membuktikan idempotensi; Bdl9iSbj.js mutation-delay; pola read-back native attendance |

Guard keamanan implementasi: own ID dari current; validasi HTTPS/host URL surat sebelum external Android intent, tidak bearer di URL; pemilih berkas sistem/stream terbatas; no real sensitive fixtures. Ini syarat keamanan, bukan klaim backend sudah diuji.

## 6. Pembatalan — peserta baca, mentor meminta, operator memutuskan

**Koreksi penting hasil tracing:** `review-participant.json` lama menyebut request cancellation “likely participant-facing”; caller membuktikan **bukan aksi peserta**. Jangan tambahkan tombol peserta yang menjalankan mutasi ini.

| ID | Kriteria | Status baseline | Bukti |
|---|---|---|---|
| C01 | Peserta membaca cancellation dari current: status/reason/requested_at/decision_notes | BELUM | S:B5hsieTz.js@678,@2441; ParticipantAccount memakai Summary tanpa actions slot |
| C02 | Kosong: **Belum ada permohonan pembatalan dari mentor.**; hubungi mentor bila perlu | BELUM | B5hsieTz.js@2663; B_BCN9w1.js@2541–2880; zLLOm7f9.js@20262 |
| C03 | PENDING/APPROVED/REJECTED/EXPIRED; tenggat sebelum efektif; due-soon dalam 3 hari; EXPIRED menyembunyikan decision_notes | BELUM | T2uViDoA.js@3169,@4019 dan fungsi T akhir; B5hsieTz.js@1377 |
| C04 | Tidak ada tombol cancellation/decision/antrean pada peserta | BUKAN-PESERTA; ketiadaan mutasi baseline dipertahankan | BOoHkZ2e.js@53384; B_BCN9w1.js@1279 |

Kontrak berikut **hanya batas hak**, bukan APK peserta:
- Mentor `GET /resignations?participant_id=<bimbingan>&page=1&limit=1` (`T2uViDoA.js@1855`).
- Mentor `POST /resignations/{id}/cancellation` JSON `{reason}`; `S:GIAu-1tI.js@44903`. Gate status SUBMITTED, effective_date masa depan menurut zona penempatan, tidak ada cancellation PENDING (`@26348`).
- Operator antrean `GET /resignations?cancellation_status=PENDING&page=1&limit=50`; filter juga APPROVED/REJECTED/EXPIRED (`T2uViDoA.js` fetchCancellationQueue; `xegZYk2Z.js`).
- Operator `POST /resignations/{id}/cancellation/decision` JSON `{decision,decision_notes?}`, decision APPROVED/REJECTED; gate PENDING dan belum efektif (`S:BjxWyha3.js@15925`). Tidak autorun; tidak untuk peserta.

## 7. Sertifikat dan dokumen

| ID | Kriteria/temuan | Status baseline | Bukti/kontrak |
|---|---|---|---|
| D01 | Predikat sertifikat kartu Evaluasi Akhir hanya periode terakhir dengan program_participant_id | DELEGASI; BELUM | S:CfGHV3ea.js@855; S:DnNsAbCe.js@241 |
| D02 | `GET /final-assessments?program_participant_id=<me.program_participant_id>` membaca predikat, bukan generate/download sertifikat | DELEGASI | DnNsAbCe.js@377; GkXNuqfZ.js@11420; teks sertifikat @2442 |
| D03 | Route/endpoint daftar/terbit/unduh sertifikat peserta | TIDAK-TERBUKTI; jangan invent `/certificates` | Semua graph/literal bundle/AST: certificate/sertifikat hanya predikat/manual |
| D04 | Upload/unduh surat resign own | BELUM | Bagian 5; bukan pusat dokumen umum |
| D05 | PDF panduan statis peserta | BELUM | `GET /user-manual/pdf/panduan-peserta.pdf` origin frontend; S:zLLOm7f9.js@122800 |
| D06 | Perjanjian magang/rekening sebagai blocker uang saku | DELEGASI; bukan bukti peserta bisa upload/edit di Monev | DsW29ASS.js: INTERNSHIP_AGREEMENT_INCOMPLETE/BANK_ACCOUNT_INCOMPLETE |
| D07 | BA/SI/SPTJM/bundel payment/data dukung/ekspor roster/surat pengecualian/deklarasi libur manajemen | BUKAN-PESERTA | Gate payment/settings; D4d-ouqK.js uploader HOLIDAY_DECLARATION/PARTICIPANT_PAYMENT_EXCLUSION_DECISION bukan fitur peserta |
| D08 | Pusat dokumen umum/CV/identitas/ubah rekening | TIDAK-TERBUKTI | Tidak ada route own-documents/full-profile/edit dalam graph/allowlist; jangan tebak backend |

## 8. Panduan, notifikasi, sesi

### Panduan — BELUM

`/dashboard/panduan`: peran sesuai hierarki (peserta bukan semua peran), daftar topik, pencarian judul/isi, cuplikan highlight, kembali ke hasil, sebelumnya/berikutnya, gambar diperbesar, panduan lengkap, PDF peserta. `S:zLLOm7f9.js@21988` manual; implementasi search `@120683`; PDF `@122800`. Konten tertanam bundle, tidak memerlukan endpoint dinamis rekaan.

### Notifikasi — PARSIAL/transport berbeda

- Asli `GET /notifications/vapid-public-key` -> data.public_key; `POST /notifications/push-subscriptions` JSON `{endpoint,keys:{p256dh,auth},user_agent}`; `DELETE /notifications/push-subscriptions` body `{endpoint}`. `S:BmYVr4cj.js` constants dan enable/disable.
- Secure context/ServiceWorker/PushManager/Notification, VAPID tersedia, izin bukan denied, user opt-in; permission denied/unsupported/server unavailable/error jelas. Enabled/disabled lokal per user; SW `/sw.js`; logout detach berbeda dari disable.
- Prompt hanya `/dashboard`, dismiss 7 hari per user; `S:BWVb7Dpn.js@667,@739`. Browser push bukan izin Android; polling native tidak otomatis setara push asli.
- Native polling review/pengumuman opt-in, initial baseline tidak membanjiri riwayat, session-generation guard, izin/channel. `N:MainActivity.kt:L249–280`; `N:ReviewMonitorRepository.kt:L27–107`. Pertahankan; feed/read-state masih gap.

### Sesi/auth — PARSIAL; jangan ganti arsitektur

- Asli `GET /auth/login` -> string/redirectUrl/redirect_uri/url; `GET /auth/login/callback` query `{code,state}`; `POST /auth/refresh`; `POST /auth/logout`; credentials include + bearer (`S:Bdl9iSbj.js`). Tidak perlu backend/DB/login password baru.
- Error: 401 auth; 403 forbidden; 409 PARTICIPANT_INACTIVE/PARTICIPANT_DEACTIVATED/PARTICIPANT_RESIGNED memuat profil ulang; 400/422/404/429/5xx/transport berbeda (`S:DYUtPvyB.js@281`). Jangan sukses palsu.
- Logout asli detach push, clear token, POST logout, SSO `https://account.kemnaker.go.id/auth/logout?continue=<frontend /logged-out>` via location.replace (`jQ4gFoIu.js`). **Beda Putus tautan lokal**.
- Native WebView resmi/origin allowlist/SSL cancel/file-content access off; token hanya setelah consent, password tidak dibaca, refresh cookie tidak disalin; token-only login ulang saat kedaluwarsa. `N:LoginActivity.kt:L67–93,L144–190`.
- SessionVault AndroidKeyStore/GCM, invalid record bukan session, ganti akun bump generation/clear review state. `N:OfficialApi.kt:L68–121` revoke lokal, clear WebView/cookie/storage, cancel scheduler. Jangan melonggarkan own-account boundaries demi paritas.

## 9. Modul delegasi — tetap tercatat, bukan diam-diam dilewatkan

| Modul | Inventaris minimum peserta/kontrak | Status baseline | Bukti |
|---|---|---|---|
| Kurikulum | Materi/type/month/duration/description; periode; fokus mentor baca saja. `GET /curriculums`, `GET /curriculums/{id}?participant_id=<own>`, `GET /participants/{own.id}/periods/{period_id}/curriculum` | DELEGASI; BELUM | CPWxqkZn.js@4256,@4311,@4407; R1hYv2tP.js |
| Bulanan | Periode/status/grade aspek/feedback/kurikulum/learning focus; own `GET /monthly-reports?participant_id=<me.id>`, detail/latest sesuai caller; predikat akhir Bagian 7 | DELEGASI; BELUM | CfGHV3ea.js@2024; GkXNuqfZ.js@9483,@10124,@10515; peserta bukan POST/PUT penilaian |
| Uang saku | Readiness/blockers/pihak penanggung jawab/pengecualian, periode/hari perhitungan/libur, waktu pengajuan/bank/rekening masked; bukan membuat klaim/edit bank. `GET /payment/claims` peserta query `{period_start}` tanpa participant_id bebas; detail own claim; readiness `{participant_id:own.id,schedule_id,period_start}` | DELEGASI; BELUM | C5nVuSE5.js@3349; DsW29ASS.js@3034,@3394,@3582 |
| Survei | Jadwal/status selesai/belum buka, bulan terakhir, schema dinamis/paginasi/required/count/submit eksplisit; selesai tidak submit lagi. `GET /surveys`, `/surveys/{id}`, `PUT /surveys/{id}/response`; payload rinci milik anak survei, jangan tebak key jawaban | DELEGASI; formulir BELUM, gate presensi ADA-STATIS | DBlD9P47.js@280,@336,@400; BRO8DOYp.js |
| Hub Perkembangan | Empat kartu, back-to `/dashboard/evaluasi`, konteks periode query | DELEGASI; BELUM asli | BugOlWwL.js; native MainActivity.kt:L339–347 |

Pembayaran admin, approval/publish mentor, konfigurasi survei, saveLearningFocus **bukan** aksi peserta. Pengajuan belum berarti uang sudah dibayar. Surat/rekening blocker bukan hak mengubahnya melalui API tebakan.

## 10. Preservasi native — jangan regresi

| ID | Kontrak yang dipertahankan | Status/bukti baseline | Gap/risiko |
|---|---|---|---|
| P01 | Presensi/detail/revisi native, validasi tanggal/status/lokasi/data | ADA-STATIS AttendanceActivity.kt:L327–430; AttendancePolicy.kt:L16–83 | Home lebih lemah dari gate repository; label bukan eligibility |
| P02 | Own profile/filter/record verification/session generation | ADA-STATIS AttendanceRepository.kt:L119–191,L195–260,L283–311,L388–400 | Modul baru jangan roster/participant_id input bebas |
| P03 | PRESENT `POST /attendances/with-daily-log` `{date,status,activity_log,lesson_learned,obstacles,latitude,longitude}`; ON_LEAVE/ABSENT `POST /attendances` `{date,status,leave_reason,participant_id}` | ADA-STATIS AttendanceRepository.kt:L315–327 | Audit tidak mengirim; jangan ubah bisnis untuk fitur baru |
| P04 | Revisi/DRAFT `PUT /daily-logs/{own.id}` `{date,activity_log,lesson_learned,obstacles,state}`; REVISION_SUBMITTED/SUBMITTED; status attendance terkunci | ADA-STATIS AttendanceRepository.kt:L300–311; AttendanceActivity.kt:L388–409 | Perbaiki uraian bukan mengubah kehadiran |
| P05 | Mutation lock/reload sebelum kirim/read-back sukses-timeout-5xx; uncertain bukan auto-retry | ADA-STATIS AttendanceRepository.kt:L272–354 | Terapkan keselamatan setara resign; jangan sambungkan ke scheduler |
| P06 | Libur NATIONAL/PROVINCE/REGENCY, normalisasi kode wilayah/pagination | ADA-STATIS AttendanceRepository.kt:L537–558 | Pertahankan perbaikan sesudah 0.4, jangan infer libur dari row attendance saja |
| P07 | Kalender periode/status, libur posisi/resmi/detail | ADA-STATIS HistoryActivity.kt:L195–225,L278–322 | Nama/sumber libur PARSIAL: repository Set tanggal, label generic Hari libur resmi; jangan buang kalender |
| P08 | Template lokal/prefill, jadwal otomatis consent **per tanggal**, guard server/lokasi/sesi | ADA-STATIS AttendanceActivity.kt:L398–404; AutoSubmitActivity.kt consent sekitar L600–625; AttendanceRepository.kt:L288–294 | Pertahankan, jangan menjadikan resign/survey/payment autorun |
| P09 | Waktu server/elapsed realtime/zona penempatan, fail closed | ADA-STATIS AttendanceRepository.kt:L422–441; MainActivity.kt:L369–381 | Jangan jam HP untuk deadline/eligibility |
| P10 | Alarm/pengingat/review polling, revoke sesi menghentikan job/state | ADA-STATIS MainActivity.kt:L236–311; OfficialApi.kt:L68–121; ReviewMonitorRepository.kt:L157–172 | Tambahan notifikasi bukan pengirim bisnis otomatis |
| P11 | Nonaktif tetap baca riwayat, presensi baru nonaktif/survei/libur terblokir | ADA-STATIS policy/repository, Home PARSIAL | AttendancePolicy.kt:L41–73; jangan hilangkan riwayat resigned |

## 11. Penerimaan implementasi berikutnya — belum dieksekusi audit ini

1. Setiap BELUM/PARSIAL/DELEGASI harus mendapat implementasi+uji atau keputusan eksplisit. TIDAK-TERBUKTI jangan diisi endpoint rekaan; BUKAN-PESERTA jangan dibuka lewat service bersama.
2. Fixture sintetis minimal saja; kosong/malformed/pagination parsial/401/403/409/429/5xx/timeout/ganti sesi saat request. Jangan log bearer/profil/berkas atau menyimpan data akun dalam repo publik.
3. Emulator/CI kelak harus membuktikan Home active/upcoming/inactive, holiday/off-day/pending/revision/filled/survey-blocked; pengumuman/read-state; Akun optional field; resign validation/confirmation/upload-failure/create-uncertain/read-back; cancellation read-only; URL dokumen aman. Audit dokumen bukan bukti emulator/CI.
4. Upload/resign/survey-submit/logout resmi dan aksi berisiko hanya tap/konfirmasi sesuai konteks; **tidak diuji melalui mutasi akun produksi**. Jangan autorun bisnis untuk membuktikan layar.
5. Regression gate: presensi/revisi/template/auto-submit terotorisasi/alarm/own-session/kalender libur regional-posisi termasuk perbaikan terbaru. Tidak perlu backend DB baru.

## 12. Verifikasi audit

Dibaca graph route, pencarian semua bundle/AST untuk profil/edit/sertifikat/dokumen, trace Home/Akun/pengumuman/warning/resign/cancellation/manual peserta, native MainActivity/AttendanceActivity/repository/login/OfficialApi/history/policy/review monitor. Bukti statis saja: **tidak mengklaim endpoint runtime-verified atau tes lulus**. Satu artefak ditulis `docs/PARITY-PARTICIPANT-INVENTORY.md`; source/tests tidak diubah; API nyata tidak dipanggil. Detail payload survei/penilaian/payment tetap audit anak terkait.

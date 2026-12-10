# Paritas peserta: Kurikulum, Evaluasi Bulanan, Evaluasi Akhir

## Ruang lingkup dan kepastian

Riset statis READ-ONLY atas frontend publik build `19f96894790078df7b8415efba6d67f22da17a6d-production`; basis repo saat mulai `540097f`. Tidak ada API authenticated, mutasi bisnis, perubahan source/test, commit, atau push. Kontrak berikut adalah **field yang benar-benar dipakai caller peserta**, bukan skema backend lengkap atau bukti izin server. Tidak memasukkan editor mentor.

Sumber lokal: `source-snapshot/` di direktori audit build tersebut; `maganghub-api-catalog.json`; `frontend-routes.json`. Untuk reproduksi, nama bundle di bawah relatif terhadap snapshot. Semua offset JS di dokumen ini **0-based UTF-16 code units**, bukan byte; offset dihitung dari isi asli, tanpa beautify. Referensi panduan memakai nomor baris.

## 1. Bukti route dan batas peran

| Hal | Bukti first-party |
| --- | --- |
| Menu `peserta` berisi Perkembangan dan active paths Kurikulum/Rapor | `BOoHkZ2e.js@51261`; `user_type` di-lowercase, pemeriksaan route dari menu `isAllowed` di `@53384` |
| `/dashboard/evaluasi` = Perkembangan Magang, bukan formulir nilai | `frontend-routes.json`: `source_offset=59963`, bundle `BugOlWwL.js`; tautan Kurikulum `BugOlWwL.js@518`, Evaluasi Bulanan `@684` |
| `/dashboard/kurikulum?period=N` | Route graph `source_offset=60130`, `R1hYv2tP.js`; komponen `ParticipantCurriculum@2104` |
| `/dashboard/rapor-bulanan?period=N` | Route graph `source_offset=62115`, `CfGHV3ea.js`; caller memakai `props.user`, bukan pilihan peserta lain |
| Evaluasi Akhir | **Tidak ada route tersendiri** pada caller ini; kartu di atas Evaluasi Bulanan, hanya ketika periode terakhir dipilih dan `user.program_participant_id` truthy (`CfGHV3ea.js@833,@884,@2608`) |

Peserta hanya membaca. `R1hYv2tP.js@1981` tidak mengirim `editable` atau callback simpan ke panel kurikulum. `DnNsAbCe.js` juga hanya mengirim `recorded` dan `mentor-name`, bukan `editable`/`offerSave`. Keberadaan PUT/POST dalam service bersama **bukan hak peserta**. Panduan peserta menegaskan batas ini (`zLLOm7f9.js`, baris 106–136).

## 2. Kontrak request aktual peserta

Base API katalog: `https://monev-api.maganghub.kemnaker.go.id/api/v1`. Semua operasi berikut GET, **tanpa request body**. Sesi/guard tetap memakai transport aplikasi yang sudah ada; jangan menambahkan jalur autentikasi atau refresh sendiri dari dokumen ini.

| Fitur | Path dan query tepat | Caller → wrapper → konsumsi |
| --- | --- | --- |
| Kurikulum periode | `/participants/{user.id}/periods/{period.start}/curriculum`; tidak ada query | `R1hYv2tP.js@791` memanggil `fetchPeriodContext(s.user.id,O.value.start)`; `CPWxqkZn.js@4367` mengembalikan `response.data` |
| Evaluasi Bulanan | `/monthly-reports?participant_id={user.id}`; tidak mengirim `period`, `start_date`, `end_date`, `limit`, atau `page` | `CfGHV3ea.js@2024`; wrapper `GkXNuqfZ.js@9403` membaca `data`, `page`, `page_size`; pemilihan periode berlangsung lokal |
| Evaluasi Akhir | `/final-assessments?program_participant_id={String(user.program_participant_id)}` | `DnNsAbCe.js@374`; wrapper `GkXNuqfZ.js@11344` membaca `response.data`; caller mengambil **elemen pertama** (`DnNsAbCe.js@425`) |

**Dua identitas berbeda:** `user.id` untuk kurikulum/bulanan; `program_participant_id` untuk nilai akhir. Jangan saling substitusi. Parameter periode kurikulum adalah tanggal awal `YYYY-MM-DD`, **bukan numeric period_id**. Nilai hanya dari profil sendiri dan periode hasil kalkulasi; jangan menawarkan arbitrary participant picker.

Service `CPWxqkZn.js` juga mempunyai `/curriculums`, `/curriculums/{id}?participant_id=...`, PUT learning-focus. Service `GkXNuqfZ.js` mempunyai monthly detail/latest/participants-period dan POST/PUT laporan/POST final. **Tidak dipanggil oleh route peserta yang ditelusuri di atas; tidak diperlukan untuk paritas ini.** Klaim role katalog yang saling berbeda diselesaikan dengan caller peserta, bukan nama service. Tidak ada kontrak mutasi peserta untuk tiga fitur ini.

### Envelope dan field yang digunakan

- Kurikulum: `{ "data": { "curriculum": { "materials": [...] }, "learning_focus": { "content": "..." } | null, "monthly_report_state": "..." | null } }`.
- `materials[]`: `id`, `subject`, `type`, `month`, `duration_days_min`, `duration_days_max`, `description` (`CPWxqkZn.js@2145,@2420,@2497`). Bentuk `curriculum.materials` diakses sebagai objek/array wajib oleh UI; data malformed harus menjadi error native, bukan diam-diam kosong.
- Bulanan: `{ "data": [report], "page": ..., "page_size": ... }`. Wrapper menolak `data` non-null yang bukan array (`GkXNuqfZ.js@9510`); null menjadi `[]`. Caller ini tidak memuat halaman berikutnya. Kelengkapan seluruh riwayat bila server memaginasi belum terbukti; jangan mengklaim seluruh riwayat hanya dari satu halaman.
- `report`: `start_date`, `end_date`, fallback `year_month`, `state`, `completed_at`, delapan grade, `curriculum_assessments[]`, legacy `curriculum_achievement_grade`, `learning_focus`, `mentor_feedback`. Pada laporan, `learning_focus` adalah **string**, berbeda dari objek `learning_focus.content` pada konteks kurikulum.
- `curriculum_assessments[]`: `curriculum_item_id`, `subject`, `grade` (`GkXNuqfZ.js@6395`). Tidak membutuhkan fetch detail materi tambahan untuk menampilkan hasil.
- Akhir: `{ "data": [{ "grade": "...", "recorded_at": "...", "mentor_name": "..." }] }`; tidak ada sorting atau pemilihan nilai terbaru di caller. Jangan mengasumsikan daftar selalu tunggal atau sudah urut berdasarkan tanggal selain penggunaan elemen pertama yang terlihat.
- Nama mentor bulanan berasal dari `user.mentor_name`; akhir memakai `recorded.mentor_name || user.mentor_name` lalu trim. Tipe ID server belum terkonfirmasi runtime; jangan hardcode Long pada seluruh ID tanpa fixture/server evidence.

## 3. Periode, prasyarat, pencocokan

Helper asli `BOi6Hzt3.js@371` membentuk periode bulanan **berjangkar pada tanggal mulai magang**, bukan bulan kalender. Dari tanggal mulai asli ditambah N bulan, hari diklem ke akhir bulan tujuan; akhir periode = awal berikutnya dikurangi satu hari, dibatasi tanggal akhir magang. Tanggal akhir inklusif. Field hasil helper: `start`, `end`, `year`, `month`.

Contoh sintetis yang dijalankan menggunakan helper asli: `2028-01-31` s.d. `2028-04-02` menghasilkan `01-31..02-28`, `02-29..03-30`, `03-31..04-02`. Jangan menambah satu bulan secara berantai dari hasil yang sudah diklem; itu menggeser tanggal 31 secara salah. Awal/akhir hilang atau rentang terbalik menghasilkan `[]`; validasi tanggal kalender pada boundary native tetap diperlukan.

- `period=N` adalah indeks **1-based** integer dalam rentang. Nilai tidak valid memakai periode yang mencakup tanggal perangkat hari ini; sebelum program pilih pertama, setelah program pilih terakhir (`BOi6Hzt3.js@722`, `R1hYv2tP.js@1193`). Jangan mengubahnya menjadi indeks 0-based pada deep link.
- Mengganti periode kurikulum mengambil konteks baru; sebelum request lama selesai data lama dikosongkan (`R1hYv2tP.js@694`). Pergantian periode bulanan hanya memilih hasil daftar yang sudah dimuat; final hanya dibaca ketika kartu aktif/mount atau programParticipantId berubah.
- Prasyarat GET kurikulum: periode terpilih dan `user.id` tersedia. Rentang magang tidak tersedia: tampilkan `Periode belum tersedia`, tanpa mengarang tanggal/periode dan tanpa request kurikulum.
- Pencocokan bulanan (`CfGHV3ea.js@949`): `.find()` pertama; bila **keduanya** `start_date` dan `end_date` truthy, bandingkan masing-masing `slice(0,10)` persis dengan batas periode. Bila salah satu tidak ada, fallback `year_month.slice(0,7) === period.start.slice(0,7)`. Jika dua tanggal tersedia tetapi tidak cocok, **jangan** fallback ke `year_month`.
- Tidak ada filter `state === COMPLETED` sebelum menampilkan report pada caller peserta. Panduan menyebut hasil setelah selesai, tetapi kode panel merender objek laporan yang ditemukan termasuk DRAFT. Catat perbedaan ini; jangan menciptakan jaminan server menyembunyikan draf.
- Prasyarat kartu akhir: ID kepesertaan tersedia, jumlah periode > 0, indeks = periode terakhir. **Tidak mensyaratkan** tanggal program berakhir, laporan bulanan COMPLETED, atau nilai akhir sudah ada. Kartu tanpa nilai tetap ada dengan empty state.

### Waktu dan pengingat

`CfGHV3ea.js@1153,@1191,@1252`: tanggal buka evaluasi = `period.end - 7 hari` (pengurangan tanggal kalender, bukan tujuh hari kerja). Pengingat hanya bila periode ada, report tidak ditemukan, loading selesai, dan tidak ada reportsError. Sebelum tanggal buka: `Evaluasi belum dapat diisi`, tanggal mentor mulai dapat mengisi. Pada tanggal buka atau sesudahnya: `Ingatkan Mentor untuk mengisi evaluasi`; tidak ada cutoff setelah akhir periode. Ini **informasi untuk peserta**, bukan membuka editor.

Tanggal pembanding memakai `serverNow` di zona provinsi penempatan (`CHeyQD39.js@236`): prefix `51,52,53,63,64,65,71,72,73,74,75,76` WITA; `81,82,91,92,93,94,95,96` WIT; lainnya WIB. Clock bersama menyinkronkan GET `/system/time`, membaca `data.datetime` dan `data.timezone` (`CHeyQD39.js@2291`), fallback jam lokal jika gagal. Periode default memakai jam perangkat; pengingat memakai serverNow + zona penempatan: dua sumber ini memang berbeda pada frontend. Jangan menambah authenticated probe untuk riset ini.

## 4. Presentasi native yang perlu dipertahankan

### Kurikulum

`Kurikulum Magang`: jumlah materi; subject, jenis, bulan, durasi, deskripsi opsional. `type` dinormalisasi trim + lowercase: `theory/teori` → Teori; `practice/practical/praktik` → Praktik; lainnya tampilkan teks asli. Bulan truthy → `Bulan ke-N`; null/0 → `Semua periode`. Durasi min=max → `N hari`; berbeda → `N–M hari` (`CPWxqkZn.js@1190,@1423`).

Kartu `Fokus Pembelajaran`, badge `Opsional`, teks dari `learning_focus.content`; kosong → `Belum ada fokus pembelajaran untuk periode ini.`. **Tidak ada input/Simpan Fokus pada peserta**, juga tidak perlu banner lock mentor. Lock `monthly_report_state === COMPLETED` di `CPWxqkZn.js@1042` hanya bekerja ketika caller memberi `editable`; bukan prasyarat peserta membaca.

Loading: `Memuat kurikulum...`; kosong sukses: `Belum ada materi untuk periode ini` + materi muncul ketika tersedia di MagangHub. HTTP404: `Kurikulum belum tersedia untuk periode ini.`; error lain: `Kurikulum gagal dimuat. Silakan coba lagi.`. Jangan samakan 404, sukses kosong, dan sesi berakhir.

### Bulanan

Panel `Penilaian Mentor`; loading `Memuat evaluasi...`; error `Penilaian gagal dimuat` + `Coba lagi` mengulangi GET daftar dengan ID sendiri; report null → `Evaluasi belum tersedia` / `Mentor belum menyelesaikan evaluasi untuk periode ini.`.

Status (`Dj-UBjbN.js@3747`): `COMPLETED` → **Selesai**, `DRAFT` → **Draf**, null/tidak dikenal → **Belum Diisi**. Metadata `Diselesaikan [oleh mentor] [pada waktu WIB]` hanya ketika `state === COMPLETED`; timestamp `completed_at`. Empty/loading/error harus terpisah. Jangan pakai status submit kehadiran untuk laporan bulanan.

Grade (`GkXNuqfZ.js@1240` dan legenda/result): `EXCELLENT` → Sangat Baik / SB; `GOOD` → Baik / B; `SUFFICIENT` → Cukup / C; `POOR` → Kurang / K. Delapan baris (`@5253`):

1. `attendance_discipline_grade`: Kehadiran dan disiplin.
2. `attitude_grade`: Sikap dan perilaku.
3. `communication_grade`: Kemampuan komunikasi.
4. `initiative_responsibility_grade`: Inisiatif dan tanggung jawab.
5. `adaptability_grade`: Kemampuan adaptasi.
6. `technical_knowledge_grade`: Pengetahuan teknis.
7. `productivity_grade`: Produktivitas dan ketepatan waktu.
8. `teamwork_grade`: Kerja sama tim.

`Capaian Kurikulum`: per materi, subject fallback `Materi kurikulum N` (1-based); grade kosong → `Nilai belum tersedia`, grade tak dikenal → `-`. Jika daftar kosong dan legacy grade ada, tampilkan `Penilaian kurikulum terdahulu`; jangan tampilkan legacy bersama daftar baru. Fokus laporan hanya tampil jika string truthy (`@6814`). `Komentar Mentor` memakai `mentor_feedback` atau `Belum ada komentar dari mentor.` (`@6998`). Render string sebagai teks, bukan HTML.

### Akhir

`Evaluasi Akhir`, predikat untuk sertifikat; opsi nilai sama, seluruhnya read-only. Record truthy → **Tercatat**, nilai tercatat dipilih, metadata `Dicatat [oleh mentor] pada [waktu] WIB`; tidak ada record → **Belum dicatat**, `Mentor belum mencatat nilai akhir.`. Timestamp `recorded_at` diformat locale `id-ID`, zona **Asia/Jakarta**, tanggal/jam menit; formatter akhir mengembalikan teks asli jika timestamp invalid (`GkXNuqfZ.js@2128`). Bulanan juga memakai WIB tetap untuk metadata, bukan zona provinsi. Invalid timestamp bulanan belum ditangani frontend; native jangan crash.

Kegagalan final saat ini ditelan service menjadi `[]` dan caller terlihat seperti belum dicatat. **Jangan mengklaim kosong jika native mengetahui request gagal**; pisahkan error/retry sebagai penguatan keselamatan, beri label bukan perilaku frontend persis. Record/grade tak dikenal tidak boleh menjadi pilihan nilai default palsu.

### Berkas unduhan

Pada route peserta + panel/service yang ditelusuri (`R1hYv2tP`, `CfGHV3ea`, `DnNsAbCe`, `CPWxqkZn`, `GkXNuqfZ`) **tidak ditemukan tombol unduh, request berkas, field URL berkas, atau kontrak PDF/CSV/XLSX**. Kata sertifikat menjelaskan kegunaan predikat; ikon `mdi-certificate-outline` bukan endpoint sertifikat. Katalog juga tidak memuat path certificate/sertifikat. Batas kesimpulan hanya build/call graph ini; **jangan menambahkan endpoint/URL unduhan tebakan** atau mengklaim backend tidak pernah punya unduhan.

## 5. Interface minimal DTO native (rancangan, bukan skema server)

Notasi berikut language-neutral/TypeScript untuk pemetaan ke Kotlin/Rust. Semua teks opsional: absent/null harus aman; field tidak dipakai dapat diabaikan. `LoadState` terpisah dari DTO sehingga error tidak menjadi data kosong.

```ts
type Id = string | number; // jenis JSON server belum terverifikasi; pertahankan nilai
// Grade/state disimpan String, bukan enum tertutup: unknown tidak boleh crash.
type Grade = string;
type OwnParticipant = {
  id: Id;
  program_participant_id?: Id | null;
  internship_start_date?: string | null;
  internship_end_date?: string | null;
  internship_location_province_code?: string | null;
  mentor_name?: string | null;
};
type Period = { start: string; end: string; year: string; month: string };
type Material = {
  id: Id; subject: string; type: string; month?: number | null;
  duration_days_min: number; duration_days_max: number;
  description?: string | null;
};
type CurriculumContext = {
  curriculum: { materials: Material[] };
  learning_focus?: { content?: string | null } | null;
  monthly_report_state?: string | null;
};
type MonthlyReport = {
  start_date?: string | null; end_date?: string | null;
  year_month?: string | null; state?: string | null; completed_at?: string | null;
  attendance_discipline_grade?: Grade | null; attitude_grade?: Grade | null;
  communication_grade?: Grade | null; initiative_responsibility_grade?: Grade | null;
  adaptability_grade?: Grade | null; technical_knowledge_grade?: Grade | null;
  productivity_grade?: Grade | null; teamwork_grade?: Grade | null;
  curriculum_assessments?: Array<{
    curriculum_item_id: Id; subject?: string | null; grade?: Grade | null;
  }> | null;
  curriculum_achievement_grade?: Grade | null;
  learning_focus?: string | null; mentor_feedback?: string | null;
};
type FinalAssessment = {
  grade?: Grade | null; recorded_at?: string | null; mentor_name?: string | null;
};
type ObjectEnvelope<T> = { data: T | null };
type MonthlyEnvelope = { data: MonthlyReport[] | null; page?: number; page_size?: number };
type FinalEnvelope = { data: FinalAssessment[] };
```

ID dipakai hanya untuk request, bukan label UI. `monthly_report_state` disertakan untuk memahami respons, **tidak** untuk mengaktifkan editor. DTO tidak membutuhkan token, cookie, endpoint mutasi, identitas peserta lain, atau file URL. Nilai default jangan menyembunyikan pelanggaran bentuk respons (`data:{}`, materials bukan array, final.data bukan array).

## 6. Fixture JSON sintetis

Seluruh ID/nama/konten berikut dibuat untuk pengujian, bukan salinan akun. Field `own`, `periods`, `expected` adalah fixture lokal, **bukan field respons server**. Tanggal sengaja masa depan agar tidak menyerupai rekaman magang nyata. Kumpulan ini memuat envelope GET dan varian kosong/error/status untuk unit test tanpa jaringan.

```json
{
  "own": {
    "id": "synthetic-participant-001",
    "program_participant_id": "synthetic-enrollment-001",
    "internship_start_date": "2028-01-31",
    "internship_end_date": "2028-04-02",
    "internship_location_province_code": "51",
    "mentor_name": "Mentor Sintetis"
  },
  "periods": [
    {"start":"2028-01-31","end":"2028-02-28","year":"2028","month":"01"},
    {"start":"2028-02-29","end":"2028-03-30","year":"2028","month":"02"},
    {"start":"2028-03-31","end":"2028-04-02","year":"2028","month":"03"}
  ],
  "curriculumResponse": {
    "data": {
      "curriculum": {"materials":[
        {"id":"synthetic-material-001","subject":"Dasar dokumentasi","type":"theory","month":1,"duration_days_min":2,"duration_days_max":2,"description":"Contoh materi sintetis."},
        {"id":"synthetic-material-002","subject":"Latihan pendampingan","type":"practical","month":null,"duration_days_min":3,"duration_days_max":5,"description":null}
      ]},
      "learning_focus":{"content":"Susun dokumentasi latihan sintetis."},
      "monthly_report_state":"COMPLETED"
    }
  },
  "monthlyResponse": {
    "data":[{
      "start_date":"2028-01-31T00:00:00Z","end_date":"2028-02-28T00:00:00Z",
      "state":"COMPLETED","completed_at":"2028-02-28T08:15:00Z",
      "attendance_discipline_grade":"EXCELLENT","attitude_grade":"GOOD",
      "communication_grade":"SUFFICIENT","initiative_responsibility_grade":"GOOD",
      "adaptability_grade":"GOOD","technical_knowledge_grade":"SUFFICIENT",
      "productivity_grade":"GOOD","teamwork_grade":"EXCELLENT",
      "curriculum_assessments":[
        {"curriculum_item_id":"synthetic-material-001","subject":"Dasar dokumentasi","grade":"GOOD"},
        {"curriculum_item_id":"synthetic-material-002","subject":null,"grade":null}
      ],
      "learning_focus":"Susun dokumentasi latihan sintetis.",
      "mentor_feedback":"Komentar latihan, bukan penilaian orang nyata."
    }],
    "page":1,"page_size":20
  },
  "finalResponse": {"data":[{"grade":"GOOD","recorded_at":"2028-04-03T02:30:00Z","mentor_name":"Mentor Sintetis"}]},
  "variants": {
    "curriculumEmpty":{"data":{"curriculum":{"materials":[]},"learning_focus":null,"monthly_report_state":null}},
    "monthlyEmpty":{"data":[],"page":1,"page_size":20},
    "monthlyNull":{"data":null},
    "legacyReport":{"year_month":"2028-02","state":"COMPLETED","curriculum_assessments":[],"curriculum_achievement_grade":"POOR","learning_focus":null,"mentor_feedback":null},
    "draftReport":{"start_date":"2028-02-29","end_date":"2028-03-30","state":"DRAFT"},
    "unknownReport":{"year_month":"2028-03","state":"FUTURE_STATE","teamwork_grade":"FUTURE_GRADE"},
    "finalEmpty":{"data":[]},
    "malformedMonthly":{"data":{}},
    "curriculum404":{"status":404},
    "unauthenticated":{"status":401},
    "serviceUnavailable":{"status":503}
  },
  "expected": {
    "firstPeriodReportState":"COMPLETED",
    "legacyMatchesSecondPeriod":true,
    "finalCardOnlyForPeriod":3,
    "finalRecordedAtDisplay":"3 April 2028 pukul 09:30 WIB",
    "firstPeriodReminderOpens":"2028-02-21",
    "participantCanEdit":false,
    "downloadSupportedByObservedCaller":false
  }
}
```

## 7. Required tests sebelum klaim paritas

1. **Request scope/guard:** tiga GET memakai identitas sendiri yang tepat; periode kurikulum tanggal awal; tidak ada POST/PUT/DELETE/editor mentor; session expired ditangani guard yang ada; tidak mengirim cookie/token ke host file lain. Tidak ada pengujian jaringan authenticated dalam riset ini.
2. **Periode:** anchor 31 Januari tahun kabisat di fixture; akhir parsial inklusif; input hilang/terbalik/invalid; sebelum/sedang/setelah program; `period` valid, 0, negatif, desimal, terlalu besar, bukan angka; prev/next batas. Jangan membuat request path dengan tanggal/ID kosong. Pergantian cepat harus menolak respons stale (frontend sendiri belum memperlihatkan cancellation).
3. **Matching:** pasangan tanggal exact; timestamp dipotong 10 karakter tanpa konversi zona; fallback year_month jika salah satu tanggal hilang; tanggal lengkap mismatch tidak fallback; hasil pertama jika duplikat; ganti periode tanpa refetch monthly. Jika pagination menunjukkan halaman lain, tandai kelengkapan tidak terverifikasi, bukan diam-diam mengklaim lengkap.
4. **Kurikulum:** loading/sukses/empty/404/5xx terpisah; materials malformed gagal validasi; type alias dan unknown; month null/0; durasi tunggal/rentang; fokus opsional; tidak ada tombol edit walau monthly_report_state belum COMPLETED.
5. **Bulanan:** COMPLETED/DRAFT/unknown/null, delapan grade, nilai tak dikenal/kosong, curriculum per-item/fallback subject, legacy hanya bila daftar kosong, fokus string bukan objek, komentar fallback; retry error bukan empty; timestamp invalid tidak crash; string markup tampil literal.
6. **Pengingat:** sehari sebelum/pada/setelah end-7, laporan ditemukan, loading/error; WIB/WITA/WIT pada pergantian hari; server clock fallback; belum membuka editor pada peserta.
7. **Akhir:** kartu hanya periode terakhir + kepesertaan tersedia, tetap tampil sebelum tanggal selesai; request `program_participant_id` bukan participant_id; empty/loading/error dibedakan; record pertama; empat predikat; fallback nama mentor; metadata WIB; invalid timestamp; tanpa unduhan atau tombol simpan.
8. **Native aksesibilitas:** TalkBack menyebut label dan nilai teks (tidak hanya warna/posisi), navigasi periode punya deskripsi, status/error dapat dibaca, teks besar tidak memotong subject/feedback, loading tidak menampilkan hasil periode sebelumnya.

### Verifikasi yang benar-benar dijalankan

- `git rev-parse --short HEAD` saat mulai: `540097f`; worktree awal bersih.
- Helper periode asli `BOi6Hzt3.js` dieksekusi offline dengan Node `v22.23.3`: rentang fixture tepat tiga periode, missing/terbalik `[]`, indeks sebelum/sedang/setelah = `0/1/2`. Tidak ada import jaringan pada helper.
- Pencarian download terbatas pada lima bundle fitur di atas: tidak ada call download/file URL; satu kecocokan kata `certificate` adalah ikon.
- Fixture JSON diperiksa dengan parser JSON lokal. Dokumen ini tidak mengklaim build Android, integrasi native, izin server, atau required tests di atas sudah lulus; semuanya perlu implementasi/test tersendiri.

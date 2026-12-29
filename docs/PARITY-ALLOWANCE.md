# Paritas peserta — Uang Saku

## Keputusan implementasi

**Terbukti: peserta melihat kesiapan, periode, pengajuan Mentor, rincian hari, rekening snapshot. Tidak terbukti: peserta mengirim klaim atau membuka preview.** Caller peserta secara eksplisit memakai `show-action: false`; satu caller `.submitClaim(...)` dan `.fetchPreview(...)` yang ditemukan berada di `MentorWorkspace`. Jangan menaikkan inferensi katalog “Participant own submission” menjadi izin first-party peserta.

Ini bukan larangan umum aksi finansial milik sendiri. Aksi milik peserta yang benar-benar didukung first-party boleh diimplementasikan dengan review/konfirmasi eksplisit. Snapshot ini belum membuktikan submit peserta; keputusan saat ini `allowReadOwn=true`, `allowPreviewOwn=unproven`, `allowSubmitOwn=unproven`. Jangan mengaktifkan dua aksi terakhir dari keberadaan wrapper bersama. QA hanya fixture/mock; tidak login, memanggil API, atau mencoba mutasi live.

**Cakupan bukti:** analisis statis snapshot build `19f96894790078df7b8415efba6d67f22da17a6d-production`; katalog/manifest pendukung, bukan otoritas role server. Sumber lokal: `/root/.local/share/maganghub-api-audit/19f96894790078df7b8415efba6d67f22da17a6d-production/source-snapshot/`. Semua offset di bawah **UTF-16 code units, 0-based**, file minified baris 1. Tidak ada rekaman respons backend yang diverifikasi dalam pekerjaan ini.

## Jejak caller dan koreksi katalog

| Bukti | Lokasi | Kesimpulan |
|---|---|---|
| Manifest `frontend-routes.json`, `/dashboard/uang-saku` | `source_offset: 62886`, bundle `CjJDVQqq.js` | Route Uang Saku; kembali `/dashboard/evaluasi`. |
| Navigasi peserta | `BOoHkZ2e.js:51261` | Uang Saku anak Perkembangan, bukan hanya empat fitur dari empat tab. |
| Halaman peserta memasok `user` ke komponen | `CjJDVQqq.js:200`, `:517` | `ParticipantStipendClaim` menerima pengguna sendiri; tidak memilih roster. |
| Pemilihan user/periode, role PPK | `C5nVuSE5.js:790` | `participant || user`; route peserta tidak memasok `participant`. |
| Alur baca `Q()` | `C5nVuSE5.js:3215` | List; detail klaim pertama jika ada; readiness jika kosong dan ID lengkap. |
| Readiness tidak punya tombol | `C5nVuSE5.js:5851` | `"show-action":!1`. Pesan “Mentor harus mengajukan …”. |
| Nominal hanya PPK | `C5nVuSE5.js:6271`, `:790` | `show-amount` berdasarkan `user_type === ppk`; peserta melihat hari, bukan nominal. |
| Dispatch halaman peserta administratif | `VWtnWtNI.js:3677` | `mentor` memakai MentorWorkspace; operator/supervisi/PPK komponen lain; peserta tidak masuk. |
| Submit/preview yang ditemukan | `GIAu-1tI.js:41839`, `:43756`, `:76387` | `MentorWorkspace`; bukan submit peserta. |
| Katalog API-073 review kedua | `maganghub-api-catalog.json`, `POST /payment/claims` | Inferensi “Participant own submission” tidak didukung caller peserta snapshot. |
| Katalog API-075/API-080 | `/payment/claims/preview`, `/payment/claims/{arg1}` | Preview bukan terbukti peserta; detail justru terbukti peserta walau review PPK menyebut outside peserta. |

Pencarian statis seluruh `.js` snapshot menemukan pemanggilan literal `.submitClaim(` dan `.fetchPreview(` hanya di `GIAu-1tI.js`. Batas: pencarian literal dan inspeksi modul relevan, bukan bukti semua kemungkinan dynamic dispatch atau kebijakan backend.

## Interface request yang diamati

`get(path, query)` memakai `params` sebagai query; `post(path, body)` memakai JSON body, bukan query (`Bdl9iSbj.js:6137`, `:6187`). Prefix di bawah relatif terhadap `apiBase` terkonfigurasi. Tidak ada parameter/body tambahan yang dibuktikan untuk alur peserta ini.

| Operasi | Request EXACT pada caller | Respons yang dibaca | Role/bukti |
|---|---|---|---|
| Daftar klaim periode sendiri | `GET /payment/claims`, query `{period_start: period.start}`; **tanpa** `participant_id`, `schedule_id`, `page`, `limit` | envelope `data[]`, `total`; hanya `data[0].id` dipilih | `C5nVuSE5.js:3215`; wrapper `DsW29ASS.js:3394` |
| Detail hasil klaim | `GET /payment/claims/${firstClaim.id}`, tanpa query/body | envelope `data` | caller sama; wrapper `DsW29ASS.js:3582` |
| Kesiapan bila list kosong | `GET /payment/claims/readiness`, query `{participant_id: String(user.id || ""), schedule_id: String(user.internship_batch_id || user.schedule_id || ""), period_start: period.start}` | envelope `data` | hanya jika dua ID nonkosong; `C5nVuSE5.js:3215`, wrapper `DsW29ASS.js:3034` |
| Preview, **bukan caller peserta** | `GET /payment/claims/preview`, query `{participant_id: selectedParticipant.id, schedule_id: resolvedScheduleId, period_start: selectedPeriod.start}` | envelope `data.calculation` | `GIAu-1tI.js:41839`; wrapper `DsW29ASS.js:3207` |
| Submit, **bukan caller peserta** | `POST /payment/claims`, body `{participant_id: selectedParticipant.id, schedule_id: resolvedScheduleId, period_start: selectedPeriod.start, acknowledge_period_end_unpaid: explicitBoolean}`; tanpa query | wrapper mengembalikan `data`; caller mengabaikan lalu refresh | `GIAu-1tI.js:43756`; wrapper `DsW29ASS.js:3748` |

Untuk alur non-peserta, `fetchClaims` dapat menerima `participant_id`/`schedule_id`; jangan menyalinnya ke query list peserta. `schedule_id` route bukan input otoritatif: caller menghitung ulang dari user. Body submit empat field di atas adalah kontrak caller Mentor yang tercatat, **bukan** schema validasi backend atau kemampuan peserta yang telah dibuktikan.

### Interface data minimum (observasi field, bukan schema server)

```typescript
type OwnPeriodQuery = { period_start: string }; // YYYY-MM-DD hasil periode lokal
type ReadinessQuery = { participant_id: string; schedule_id: string; period_start: string };
type ClaimsEnvelope = { data?: Array<{ id: unknown }>; total?: number };
type DetailEnvelope = { data: ClaimDetail };
type ReadinessEnvelope = { data: Readiness };
type Readiness = {
  ready?: boolean;
  blockers?: Array<{ code: string; message?: string; justification?: string; dates?: string[] }>;
  submission_window?: { is_open: boolean; opens_at: string; closes_at: string; time_zone: string };
  final_survey?: {
    required?: boolean; participant_configured?: boolean; participant_answered?: boolean;
    mentor_required?: boolean; mentor_configured?: boolean; mentor_answered?: boolean;
  };
  requirements?: { bank_account?: boolean; internship_agreement?: boolean };
  period_end_attendance?: { requires_unpaid_acknowledgement?: boolean; date: string };
};
type ClaimDetail = {
  id?: unknown; submitted_at?: string;
  total_working_days?: number; payable_days?: number; present_days?: number; paid_leave_days?: number;
  absent_days?: number; rejected_days?: number; missing_days?: number; unpaid_leave_days?: number;
  ineligible_days?: number; amount?: number; // amount hanya tampil untuk PPK di caller ini
  bank_account_snapshot?: BankSnapshot; bank_account?: BankSnapshot;
  calculation_snapshot?: {
    attendance?: { present_dates?: string[]; paid_leave_dates?: string[]; unpaid_leave_dates?: string[];
      absent_dates?: string[]; rejected_dates?: string[]; missing_dates?: string[] };
    ineligible_working_dates?: string[];
    working_day_calendar?: {
      position_off_day_dates?: string[]; applied_holidays?: Array<{date: string; name?: string}>;
    };
  };
};
type BankSnapshot = {
  bank_name?: string; account_number?: string; bank_account_number?: string;
  account_holder_name?: string; bank_account_holder_name?: string;
};
// Referensi kontrak Mentor; jangan expose sebagai aksi peserta tanpa bukti tambahan.
type SharedPreview = { data: { calculation: {
  payable_days: number; total_working_days: number; present_days?: number; paid_leave_days?: number;
  paid_leave_limit?: number; unpaid_dates?: Array<{date: string; reason: string}>;
} } };
type SharedSubmitBody = ReadinessQuery & { acknowledge_period_end_unpaid: boolean };
```

`unknown` ID sengaja: wrapper tidak membuktikan numeric/UUID/string backend. Tipe angka adalah kebutuhan renderer (`Number(...)`, aritmetika), bukan bukti wire selalu angka. Jangan kirim field respons balik sebagai body atau mengisi field hilang dengan status sukses.

Respons detail: `BC2-_yHZ.js:810..` menghitung hari tak dibayar `max(0,total_working_days-payable_days)` dan persentase `floor(payable_days/total_working_days*100)` jika total nonzero. Tidak membuktikan jumlah kategori selalu konsisten. Rekening memilih `bank_account_snapshot || bank_account || {}`, nomor `account_number || bank_account_number`, nama pemilik fallback. Snapshot saat diajukan; bukan rekening terkini yang bebas diedit di halaman ini. Rincian tanggal dari `Dv7LjpcM.js:966`; hari libur/posisi dinormalisasi format tanggal, unik, urut (`:167`). Preview Mentor membaca `data.calculation.*` pada `GIAu-1tI.js:7740`; alasan yang dikenal `LEAVE_LIMIT_EXCEEDED`, `ABSENT`, `ATTENDANCE_REJECTED`, `MISSING_ATTENDANCE`, `OUTSIDE_ACTIVE_PERIOD`; lainnya fallback umum. Preview bukan hasil final; UI menyatakan dihitung ulang saat submit.

## Status, readiness, gates

- **Belum memuat/loading**: spinner dan label aksesibel; **gagal baca**: “Periksa koneksi Anda, lalu coba lagi.”; retry menjalankan ulang alur baca. **Tidak ada periode**: tidak memanggil API. **List kosong/readiness tidak tersedia**: empty-state, jangan menganggap siap.
- **Klaim ada**: fetch detail klaim pertama; tampil “Pembayaran uang saku telah diajukan”, `submitted_at` sebagai waktu Mentor, rincian hari/rekening/tanggal. `status`, `paid_at`, status transfer/bank, nomor bukti, endpoint unduh **tidak dibaca oleh caller peserta ini**. “Diajukan” bukan “uang diterima” atau bukti pembayaran selesai.
- **Tanpa klaim, readiness tersedia**: tampil persyaratan dan banner jendela. `submission_window.is_open` menentukan terbuka; bila tertutup, waktu `opens_at` menentukan belum dibuka versus sudah ditutup. Zona `WIB/Asia/Jakarta`, `WITA/Asia/Makassar`, `WIT/Asia/Jayapura`; waktu pengajuan klaim tampil WIB. Zona/timestamp asing atau tidak valid harus jadi uncertainty, bukan crash/status palsu.
- `PARTICIPANT_PAYMENT_INELIGIBLE`: satu baris tidak dapat dibayar, `justification` sebagai referensi keputusan; short-circuit. `PARTICIPANT_NOT_ELIGIBLE`: satu baris tidak ada tanggal memenuhi syarat, short-circuit. Kedua kasus meniadakan banner jendela pada peserta.
- `ATTENDANCE_PENDING_APPROVAL`, `MONTHLY_REPORT_INCOMPLETE`: tindakan **Mentor**. Peserta tidak diberi tombol approve/evaluasi atas nama Mentor.
- Survei: `final_survey.required && participant_configured` menampilkan `participant_answered`; CTA peserta `/dashboard/survey` jika belum. `FINAL_SURVEY_NOT_CONFIGURED` milik pengelola. `mentor_required && mentor_configured` menampilkan `mentor_answered`; `MENTOR_FINAL_SURVEY_NOT_CONFIGURED` milik pengelola. `FINAL_SURVEY_INCOMPLETE`/`MENTOR_FINAL_SURVEY_INCOMPLETE` dikenal mapper, tetapi baris aktual bergantung field survei; field tidak lengkap jangan dianggap lolos.
- Rekening/perjanjian muncul hanya bila `requirements.bank_account === true` / `requirements.internship_agreement === true`; blocker `BANK_ACCOUNT_INCOMPLETE` / `INTERNSHIP_AGREEMENT_INCOMPLETE` menentukan gagal. Teks mengarahkan kelengkapan di MagangHub; caller Uang Saku tidak membuktikan endpoint edit/link langsung.
- `period_end_attendance.requires_unpaid_acknowledgement === true`: baris warning walau `ready=false`; menjelaskan tanggal akhir tidak dibayar jika dilanjutkan. Warning **lolos mapper** `every(check => check.ready || check.warning)`; bukan persetujuan otomatis pengguna.
- Mapper mengenal `SUBMISSION_WINDOW_CLOSED` tetapi tidak membuat barisnya; `CLAIM_ALREADY_EXISTS` sengaja tidak jadi baris. **Persyaratan lengkap tidak sama dengan boleh submit**: window bisa tertutup, klaim bisa sudah ada, `readiness.ready` bisa false. Blocker tak dikenal ditampilkan gagal memakai `message`/fallback; urutan Mentor, peserta, pengelola, lainnya. Sumber `DsW29ASS.js:376`, `:3827`, `:4111`; konsumsi peserta `C5nVuSE5.js:1308`, `:2077`.

### Action allowed dan review

| Aksi | Keputusan peserta |
|---|---|
| Baca list/detail/readiness sendiri, retry, pindah periode | Terbukti, boleh. Bind identitas session; tidak menerima ID peserta arbitrer dari deep link. |
| Isi survei sendiri | CTA sah; kontrak survei di luar dokumen ini. |
| Buka preview/submit klaim sendiri | Belum terbukti dalam snapshot. Jangan aktifkan hanya karena finansial diizinkan secara prinsip atau endpoint tersedia. Butuh bukti first-party/capability server spesifik peserta. |
| Approve kehadiran, evaluasi Mentor, submit atas nama peserta lain | Bukan aksi peserta. |
| Park/unpark, refresh/confirm/selection, bundle/gross-cash, pengaturan periode/PPK | Bukan aksi peserta; prefix `/payment` tidak cukup untuk menentukan role. |

Bila bukti baru mengesahkan submit peserta: hanya periode dan pemilik sendiri; readiness fresh `ready === true`; jendela terbuka; belum ada klaim; tidak ada blocker tak dikenal; preview fresh berhasil untuk tuple pemilik/jadwal/periode yang sama; review hari dibayar/tidak dibayar dan konsekuensi penguncian; konfirmasi eksplisit; acknowledgement tanggal akhir default `false`, hanya `true` setelah persetujuan spesifik. Perubahan konteks membatalkan review. Satu request saat in-flight; jangan retry POST otomatis setelah timeout/5xx/abort. Ini **rekomendasi implementasi aman**, bukan kemampuan peserta yang teramati.

Workflow Mentor pembanding: readiness card disabled bila `!ready` (`GIAu-1tI.js:62653`), `Bo()` memeriksa window lalu preview (`:41839`), dialog memperingatkan penguncian hitungan/kehadiran (`:24869`), acknowledgement khusus (`:75179`), `Uo()` memeriksa window lagi lalu submit (`:43756`); reset acknowledgement saat dialog ditutup (`:45202`). Handler submit tidak membuktikan validasi backend/ownership/idempotensi. Jangan mengeksekusinya untuk QA.

## Periode dan deep link

Sumber `BOi6Hzt3.js:371`, `:722`, `:961`; caller `C5nVuSE5.js:3646`, `:3849`.

- Periode dihitung lokal dari `internship_start_date` dan `internship_end_date`, bukan endpoint periode pembayaran/admin. Tanggal awal asli menjadi anchor bulanan; hari akhir = satu hari sebelum anchor berikutnya, clamp ke akhir magang. Anchor selalu dari tanggal awal asli, bukan hasil clamp periode sebelumnya.
- Contoh sintetis: `2030-01-31..2030-04-02` menghasilkan `01-31..02-27`, `02-28..03-30`, `03-31..04-02`.
- Prop `periodStart` mendahului query `period_start`; array query mengambil elemen pertama. `period_start` harus cocok start periode. Salah: pesan “Periode yang dipilih tidak sesuai dengan jadwal peserta.”; tidak fetch. Legacy query `period` adalah indeks 1-based jika tidak ada start. Query `period_number` dibuang saat normalisasi, bukan selector yang dipakai resolver.
- Default periode yang mencakup tanggal lokal browser; sebelum awal pilih pertama, sesudah akhir pilih terakhir. Tidak ada bukti default berdasarkan waktu server. Native sebaiknya menyatakan zona yang dipakai, bukan mengklaim persis sama pada semua zona.
- Sesudah mount/perpindahan: pertahankan query lain, hapus `period`/`period_number`, set `schedule_id` hasil user dan `period_start`; prev/next dibatasi rentang. ID/jadwal tidak lengkap: list masih dapat dibaca, readiness dilewati.
- Parser source memakai `Date` lokal dan cek `NaN`; bukan validator tanggal kalender ketat. Native harus validasi input tanggal pada trust boundary, tanpa menganggap format regex cukup.

## Readback dan uncertainty

1. Baca biasa: list `data[0].id` lalu GET detail ID itu. Tidak ada asumsi list sudah berisi snapshot lengkap. Kalau detail gagal, tampil gagal, bukan berhasil dengan detail lama. Snapshot source hanya memilih klaim pertama; uniqueness/order server belum dibuktikan.
2. Submit pembanding: wrapper mengembalikan `.data`, Mentor mengabaikannya lalu memanggil refresh workflow dan detail. Ini readback UI, bukan jaminan commit server. Untuk implementasi baru, setelah HTTP sukses tetap GET list periode lalu GET detail claim terkait; baru tandai terverifikasi jika identitas/periode yang tersedia cocok.
3. Timeout/abort/koneksi putus/5xx setelah POST: hasil **belum diketahui**, bukan gagal pasti dan bukan sukses. Baca ulang list periode/detail sendiri; bila belum terlihat atau baca gagal, tetap uncertain, jangan POST ulang otomatis. Tidak ditemukan idempotency key/endpoint rekonsiliasi/keunikan transaksi yang dapat membuktikan tidak terjadi submit.
4. `Bdl9iSbj.js:2207` menormalisasi error `statusCode`, `message`, data error; `reference_id` dari `X-Trace-ID`/`X-Request-ID`, `transport_error=true` bila tidak ada status; default timeout request 20 detik (`:2918`). Caller peserta mengubah error ke pesan koneksi generik. Nilai 401/403/409/422 spesifik allowance **tidak terbukti**; native boleh menangani kelas error tanpa mengarang arti backend. Wrapper bersama memiliki jalur refresh autentikasi/retry satu kali; jangan menganggap semantik POST idempotent.
5. DTO unknown/malformed, empty data, field wajib konteks hilang, server `ready` tidak sinkron dengan checklist: tampil “belum dapat dipastikan”; simpan error/reference ID terbatas, tanpa rekening/token/raw body di log publik. Lindungi akun setelah logout/pergantian peserta/periode; respons request lama tidak boleh menimpa konteks baru. Request generation/cancellation adalah rekomendasi native; belum ada bukti guard lengkap pada caller source.

## Fixture minimal — seluruhnya sintetis

Tidak menyalin roster, profil, rekening, token, atau respons akun nyata. Angka/tanggal fixture bukan hasil API. Overlay readiness menguji variasi tanpa menduplikasi payload besar.

```json
{
  "user": {"id":"participant-fixture","user_type":"peserta","internship_batch_id":"schedule-fixture","internship_start_date":"2030-01-31","internship_end_date":"2030-04-02"},
  "emptyClaims": {"data":[],"total":0},
  "existingClaims": {"data":[{"id":"claim-fixture"}],"total":1},
  "ready": {"data":{"ready":true,"blockers":[],"submission_window":{"is_open":true,"opens_at":"2030-02-27T00:00:00+07:00","closes_at":"2030-02-28T23:59:00+07:00","time_zone":"WIB"}}},
  "readinessOverlays": {
    "closed":{"ready":false,"blockers":[{"code":"SUBMISSION_WINDOW_CLOSED"}],"submission_window":{"is_open":false}},
    "mentorPending":{"ready":false,"blockers":[{"code":"ATTENDANCE_PENDING_APPROVAL"},{"code":"MONTHLY_REPORT_INCOMPLETE"}]},
    "surveyPending":{"ready":false,"blockers":[{"code":"FINAL_SURVEY_INCOMPLETE"}],"final_survey":{"required":true,"participant_configured":true,"participant_answered":false}},
    "bankPending":{"ready":false,"requirements":{"bank_account":true},"blockers":[{"code":"BANK_ACCOUNT_INCOMPLETE"}]},
    "ineligible":{"ready":false,"blockers":[{"code":"PARTICIPANT_PAYMENT_INELIGIBLE","justification":"KEPUTUSAN-SINTETIS"}]},
    "unpaidEnd":{"period_end_attendance":{"requires_unpaid_acknowledgement":true,"date":"2030-02-27"}},
    "unknownBlocker":{"ready":false,"blockers":[{"code":"SYNTHETIC_NEW_BLOCKER","message":"Fixture perlu ditinjau"}]}
  },
  "detail":{"data":{"id":"claim-fixture","submitted_at":"2030-02-27T09:00:00+07:00","total_working_days":2,"payable_days":1,"present_days":1,"paid_leave_days":0,"absent_days":0,"rejected_days":0,"missing_days":1,"unpaid_leave_days":0,"ineligible_days":0,"bank_account_snapshot":{"bank_name":"BANK-FIXTURE","account_number":"0000000000","account_holder_name":"PENERIMA SINTETIS"},"calculation_snapshot":{"attendance":{"present_dates":["2030-02-26"],"missing_dates":["2030-02-27"]},"working_day_calendar":{"position_off_day_dates":[],"applied_holidays":[]}}}},
  "mentorPreviewOnly":{"data":{"calculation":{"total_working_days":2,"payable_days":1,"present_days":1,"paid_leave_days":0,"paid_leave_limit":2,"unpaid_dates":[{"date":"2030-02-27","reason":"MISSING_ATTENDANCE"}]}}},
  "uncertainError":{"statusCode":503,"data":{"transport_error":true,"reference_id":"FIXTURE-TRACE"},"message":"Fixture transport terputus"}
}
```

`readinessOverlays` deep-merge hanya field skenario ke `ready.data`; payload overlay bukan respons mandiri lengkap. Fixture detail sengaja kecil, bukan klaim jumlah hari seluruh periode. Nominal tidak disertakan karena peserta tidak menampilkannya.

## Test offline yang benar-benar dijalankan

**Hasil: 11 pemeriksaan lulus, exit 0; transport mock; network=0; production writes=0.** Menjalankan potongan fungsi snapshot dengan `new Function` lokal, bukan app/browser atau backend. Harness tidak mengimpor bootstrap, tidak memakai HTTP, `fetch`, atau login. Uji awal harness perlu melengkapi closure `j` mapper; perbaikan hanya kode harness in-memory, bukan source snapshot/aplikasi.

Blok berikut executable dengan Node.js yang sudah tersedia. `process.argv[1]` harus path snapshot; simpan/running harness di scratch bila diperlukan, jangan di source/tests proyek. Tidak ada test produksi diubah.

```javascript
const fs=require('fs'),assert=require('assert/strict');
const root=process.argv[1], read=n=>fs.readFileSync(root+'/'+n,'utf8');
let count=0;function check(name,f){return Promise.resolve().then(f).then(()=>{count++;console.log('PASS '+name)})}
const serviceText=read('DsW29ASS.js');
const factory=serviceText.slice(serviceText.indexOf('A=()=>'),serviceText.indexOf(',j=new Set'));
const calls=[];let replies={list:{data:[],total:0},readiness:{data:{ready:true,blockers:[]}},detail:{data:{id:'claim-fixture'}},preview:{data:{calculation:{payable_days:1}}}};
const get=async(path,query)=>{calls.push({method:'GET',path,query}); if(path.endsWith('/readiness'))return replies.readiness;if(path.endsWith('/preview'))return replies.preview;if(path==='/payment/claims')return replies.list;return replies.detail};
const post=async(path,body)=>{calls.push({method:'POST',path,body});return {data:{id:'claim-fixture'}}};
const service=new Function('h','a','return ('+factory.slice(2)+')')(()=>({get,post}),v=>({value:v}))();
const qtext=read('C5nVuSE5.js');const qfn=qtext.slice(qtext.indexOf('async function Q()'),qtext.indexOf('async function $(e)'));
const F={value:''},B={value:{start:'2030-01-31'}},L={value:'peserta'},I={value:{id:'participant-fixture'}},K={value:'participant-fixture'},G={value:'schedule-fixture'};
const Q=new Function('F','N','B','L','I','K','G',qfn+';return Q')(F,service,B,L,I,K,G);
const ptext=read('BOi6Hzt3.js');const periods=new Function(ptext.slice(0,ptext.indexOf('export{'))+';return {build:r,pick:i,resolve:o}')();
const checks=new Function('S','const '+serviceText.slice(serviceText.indexOf('j=new Set'),serviceText.indexOf(';export{'))+';return M')(d=>d);
(async()=>{
 await check('participant exact list/readiness query; no preview/post',async()=>{calls.length=0;await Q();assert.deepEqual(calls,[{method:'GET',path:'/payment/claims',query:{period_start:'2030-01-31'}},{method:'GET',path:'/payment/claims/readiness',query:{participant_id:'participant-fixture',schedule_id:'schedule-fixture',period_start:'2030-01-31'}}]);});
 await check('existing first claim readback; no readiness',async()=>{calls.length=0;replies.list={data:[{id:'claim-fixture'},{id:'ignored-fixture'}],total:2};await Q();assert.deepEqual(calls.map(c=>c.path),['/payment/claims','/payment/claims/claim-fixture']);assert.equal(service.claims.value[0].id,'claim-fixture');});
 await check('no period produces no calls',async()=>{calls.length=0;B.value=null;await Q();assert.equal(calls.length,0);assert.equal(service.readiness.value,null);B.value={start:'2030-01-31'};});
 await check('wrapper POST exact body only; synthetic mock transport',async()=>{calls.length=0;const body={participant_id:'participant-fixture',schedule_id:'schedule-fixture',period_start:'2030-01-31',acknowledge_period_end_unpaid:false};await service.submitClaim(body);assert.deepEqual(calls,[{method:'POST',path:'/payment/claims',body}]);});
 await check('preview wrapper GET exact query; not participant caller',async()=>{calls.length=0;const query={participant_id:'participant-fixture',schedule_id:'schedule-fixture',period_start:'2030-01-31'};const result=await service.fetchPreview(query);assert.deepEqual(calls,[{method:'GET',path:'/payment/claims/preview',query}]);assert.equal(result.calculation.payable_days,1);});
 await check('periods anchor original start, clamp and truncate',()=>{assert.deepEqual(periods.build('2030-01-31','2030-04-02').map(p=>[p.start,p.end]),[['2030-01-31','2030-02-27'],['2030-02-28','2030-03-30'],['2030-03-31','2030-04-02']]);});
 await check('period invalid start; legacy index; default date injected',()=>{const p=periods.build('2030-01-31','2030-04-02');assert.equal(periods.resolve(p,'2030-02-01'),-1);assert.equal(periods.resolve(p,undefined,'2'),1);assert.equal(periods.pick(p,new Date(2030,2,1)),1);assert.deepEqual(periods.build('',null),[]);});
 await check('payment ineligible short circuit with justification',()=>{const c=checks({blockers:[{code:'PARTICIPANT_PAYMENT_INELIGIBLE',justification:'KEPUTUSAN-SINTETIS'}]});assert.equal(c.length,1);assert.equal(c[0].ready,false);assert.match(c[0].detail,/KEPUTUSAN-SINTETIS/);});
 await check('unpaid warning remains passable; unknown blocker fails',()=>{const c=checks({blockers:[],period_end_attendance:{requires_unpaid_acknowledgement:true,date:'2030-02-27'}});assert.equal(c.every(c=>c.ready||c.warning),true);const u=checks({blockers:[{code:'SYNTHETIC_NEW_BLOCKER',message:'fixture'}]});assert.equal(u.every(c=>c.ready||c.warning),false);});
 await check('closed submission window not inferred from check completeness',()=>{const c=checks({ready:false,submission_window:{is_open:false},blockers:[{code:'SUBMISSION_WINDOW_CLOSED'}]});assert.equal(c.every(c=>c.ready||c.warning),true);});
 await check('participant caller action absent; only mentor submission callsite',()=>{assert(qtext.includes('"show-action":!1'));assert(!qtext.includes('.fetchPreview('));assert(!qtext.includes('.submitClaim('));const hits=fs.readdirSync(root).filter(n=>n.endsWith('.js')&&read(n).includes('.submitClaim('));assert.deepEqual(hits,['GIAu-1tI.js']);});
 console.log('RESULT '+count+' offline checks passed; network=0; production writes=0');
})().catch(e=>{console.error(e);process.exitCode=1});
```

Untuk menjalankan ulang langsung dari dokumen tanpa membuat file tambahan:

```bash
python3 -c 'from pathlib import Path; import subprocess; d=Path("/opt/maganghub-companion/docs/PARITY-ALLOWANCE.md").read_text(); js=d.split("```javascript\n",1)[1].split("\n```",1)[0]; subprocess.run(["node","-e",js,"/root/.local/share/maganghub-api-audit/19f96894790078df7b8415efba6d67f22da17a6d-production/source-snapshot"],check=True)'
```

### Acceptance tests native berikutnya (belum dijalankan; fixture saja)

- Empty/loading/error/ready/closed/ineligible/unknown-blocker; tidak merender “dibayar” dari keberadaan claim.
- DTO detail menampilkan kategori/tanggal/rekening snapshot; nominal tersembunyi peserta; log tidak memuat rekening; malformed response tidak jadi sukses.
- Query peserta tepat, daftar tanpa `participant_id`/`schedule_id`; detail dari ID list; readiness hanya jika list kosong + dua ID lengkap; periode invalid tidak fetch.
- Tidak ada tombol submit/preview peserta berdasarkan bukti kini; tidak ada akses payment admin. Jika capability peserta kelak terbukti, tambahkan review/konfirmasi/acknowledgement/gates, double-tap, uncertain readback, tanpa POST otomatis.
- Pindah periode/logout saat response lama tiba: tidak menampilkan data konteks sebelumnya; uji memakai delayed mock.

## Risiko belum terselesaikan

- **Tinggi — hak submit/preview peserta:** tak terbukti; inferensi katalog kontradiktif. Bukti dibutuhkan dari caller first-party peserta versi baru atau kontrak capability resmi, bukan mencoba live.
- **Tinggi — backend ownership/role enforcement/idempotensi:** belum diuji; daftar tanpa ID mengandalkan session backend. Detail ID arbitrer tidak boleh dipakai untuk eksplorasi akun lain.
- **Tinggi — hasil mutasi tak diketahui:** tidak ada bukti idempotency key/constraint/readback definitif; jangan mengulang otomatis.
- **Sedang — schema/status transfer/jendela:** wire schema lengkap, enum status pembayaran, nominal peserta, pagination/order/keunikan claim, kasus survei parsial belum dibuktikan. Sumber hanya field yang dikonsumsi UI.
- **Sedang — tanggal/zona dan stale state:** Date lokal browser, timestamp/zona invalid, respons lambat/ganti periode perlu guard native; offline checks tidak menguji rendering Android maupun server.

Perubahan pekerjaan ini: **hanya dokumen ini**. Tidak ada source/tests aplikasi, commit, push, QA API, login, atau data pribadi nyata.

## 0.8.3: diagnosis dan toleransi bentuk

Keluhan: layar Uang Saku gagal dimuat dengan pesan generik. Tidak ada rekaman respons backend dan API resmi tidak dapat dipanggil dari lingkungan pengembangan, jadi perubahan ini berbasis analisis kode terhadap kontrak caller di atas, **bukan** bukti dari akun nyata.

- Setiap penolakan data kini membawa kode bentuk tetap (`milik.period_start`, `klaim.total_berubah`, `bidang.<nama field>` dan sebagainya), tanpa nilai respons, id, nominal atau rekening. Kode terakhir disimpan lokal (throttle 1 jam), dihapus saat muat sukses, dan tampil di Diagnosis ("Uang Saku, kegagalan terakhir"). Kegagalan jaringan yang dapat diulang tidak dicatat.
- `period_start` pada baris klaim/detail menerima tanggal yang sama bila ditulis sebagai timestamp (`2030-01-31T00:00:00Z`); tanggal lain tetap dianggap data asing dan ditolak. Hitungan hari menerima string digit murni; tanda, desimal atau teks tetap ditolak. Boolean tetap harus boolean sungguhan.
- Baris informasi opsional (jam pengajuan, rekening snapshot, tanggal rinci/kalender libur, jendela pengajuan) yang berbentuk tak terduga menjadi "Belum dapat dipastikan" alih-alih menggagalkan seluruh layar. Identitas, kepemilikan (`participant_id`, `schedule_id`, periode), ID klaim, paginasi, hitungan hari, dan `ready` tetap fail-closed.
- Tetap baca-saja: tanpa nominal, tanpa tombol kirim/preview (`allowSubmitOwn=unproven`).

## 0.9.1: daftar klaim satu permintaan

Laporan pengguna di akun nyata: `kode: klaim.halaman`, yaitu nilai `page` di respons daftar klaim tidak sama dengan nomor halaman yang diasumsikan aplikasi. Caller resmi peserta (tabel di atas) memanggil `GET /payment/claims` sekali dengan `period_start` saja dan hanya memakai `data[0].id`. Aplikasi kini melakukan hal yang sama: satu permintaan, field paginasi tidak ditafsirkan. Pemeriksaan kepemilikan tiap baris, ID ganda, dan ID klaim tetap fail-closed.

Bukti akun nyata (HAR dari pengguna, dibaca lokal dan tidak disimpan; hanya bentuk, tanpa nilai): daftar klaim kosong dikembalikan sebagai `{"data":[],"page":0,"page_size":0,"total":0}`, yang dulu ditolak oleh pemeriksaan `page`/`page_size`. Respons readiness memuat `participant_id` = `id` profil, `schedule_id` = `internship_batch_id`, `period_start` = tanggal mulai magang, `submission_window` dengan `closes_at` berpresisi nanodetik dan field tambahan `source`, serta blocker `SUBMISSION_WINDOW_CLOSED`. Bentuk ini menjadi tes regresi `AllowanceToleranceTest.realEmptyListWithPageZeroFallsThroughToReadiness` (nilai sintetis).

## Simulasi uang saku (0.24.0)

Permintaan pengguna: simulasi berdasarkan presensi yang sudah tercatat, memakai perhitungan Kemnaker beserta potongannya. Kode: `AllowanceSimulation.kt`, `AllowanceSimulationView.kt`.

| Aturan | Sumber | Pemakaian |
|---|---|---|
| Hari hadir ÷ hari pemagangan dalam satu bulan × besaran yang ditetapkan | Keputusan Dirjen 2/4071/HK.05/X/2025 (juknis) | `estimate = besaran × hari dibayar ÷ hari kerja periode`, dibulatkan ke bawah |
| Izin atau sakit yang disetujui tetap dibayar sampai 3 hari; hari keempat dipotong | Penjelasan Kemnaker di media (Kompas, detik, CNBC Indonesia); selaras dengan `paid_leave_limit` dan `LEAVE_LIMIT_EXCEEDED` pada API resmi | `PAID_LEAVE_DAYS = 3` per periode |
| Tidak hadir, ditolak, tidak tercatat | Kategori tidak dibayar pada klaim resmi | Potongan per hari dengan alasannya |
| Hari libur resmi dan jadwal libur posisi | `working_day_calendar` pada klaim resmi | Tidak masuk hari kerja |
| Besaran per kabupaten/kota | Kepmenaker 252/2026 | Terisi otomatis untuk 7 daerah yang angkanya terkonfirmasi di pemberitaan; selain itu diisi pengguna |
| Iuran JKK dan JKM dibayar Kemnaker | Juknis 2025; contoh pada PMK 6/2026 | Tidak memotong |
| PPh 21 ditanggung pemerintah, masa pajak Oktober 2025 sampai Desember 2026 | PMK 6/2026 | Setelah itu ditulis "Belum dihitung" |

- Bila Mentor sudah mengajukan, `total_working_days` dan `payable_days` resmi menggantikan riwayat presensi. Kategori hanya dipakai bila jumlahnya menjelaskan seluruh hari yang tidak dibayar.
- Riwayat, hari libur, atau `off_days` yang tidak tersedia berarti tidak ada angka, bukan angka perkiraan.
- Batas bukti: teks juknis, Kepmenaker 252/2026 dan PMK 6/2026 dibaca lewat kutipan hasil pencarian, bukan PDF utuh. Batas 3 hari tidak ditemukan pada kutipan juknis. Besaran dan pajak untuk 2027 belum ditemukan.
- Bidang `amount` pada respons klaim tetap tidak dibaca dan tidak ditampilkan.

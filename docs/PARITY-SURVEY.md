# Paritas Survei peserta — kontrak first-party dari snapshot

## Hasil dan batas bukti

**Formulir peserta EMBEDDED, bukan tautan formulir eksternal.** Halaman `/dashboard/survey` memuat daftar first-party, mengambil `schema` first-party, membuat model SurveyJS, merender `SurveyComponent`, mengirim jawaban ke first-party. `external_survey_id` hanya terlihat pada perekaman definisi admin; `studio.surveys.io` disebut sebagai sumber ID. Tidak ada URL survei peserta yang dipakai aplikasi pada alur ini. Jangan mengganti alur dengan browser eksternal berdasarkan nama `external_survey_id`.

Bukti: analisis statis snapshot lokal + eksekusi wrapper/helper terisolasi memakai data sintetis. **Tidak ada login, panggilan HTTP/API, pengiriman respons nyata, atau perubahan source/tests.** Tidak ada payload produksi terautentikasi; isi pertanyaan produksi, daftar tipe yang benar-benar dipakai produksi, tipe scalar ID, nullability wajib backend, status HTTP spesifik, dan kontrak server belum terbukti. Nama field di bawah persis consumer bundle, bukan OpenAPI yang ditebak.

Snapshot:
`/root/.local/share/maganghub-api-audit/19f96894790078df7b8415efba6d67f22da17a6d-production/source-snapshot/`

Indeks rute:
`/root/.local/share/maganghub-api-audit/19f96894790078df7b8415efba6d67f22da17a6d-production/frontend-routes.json`

## 1. End-to-end, metode, envelope

| Operasi | Kontrak persis | Consumer |
|---|---|---|
| Daftar | `GET /surveys`, tanpa query/body; hasil `response.data ?? []` | `DBlD9P47.js:listSurveys` |
| Detail | `GET /surveys/${id}`; hasil `response.data` | `getSurvey` |
| Kirim | **`PUT /surveys/${scheduleId}/response`**, body `{version_id: versionId, answers: model.data}`; hasil `response.data` | `submitSurvey` + komponen Survey |
| Readback | Sesudah PUT resolve, emit `close-survey`; parent menjalankan ulang **GET daftar**, memilih ulang jadwal, mengambil detail lagi hanya jika `state === "AVAILABLE"` | handler `onCloseSurvey:_` |

ID untuk detail berasal dari pilihan daftar. ID untuk PUT berasal dari **`detail.id`**, bukan asumsi ID respons atau pertanyaan; versi berasal dari **`detail.version_id`**. Wrapper menginterpolasi ID tanpa encoding/validasi tambahan; implementasi native tetap wajib validasi trust boundary, jangan menganggap sintaks ID diketahui.

`Bdl9iSbj.js`: base URL `runtimeConfig.public.apiBase`; metode `get`/`put` dipetakan ke GET/PUT; request memakai `credentials: "include"`, state token auth bila ada, build header bila dikonfigurasi, timeout default 20.000 ms. Tidak ada base URL survei eksternal yang dioverride wrapper. Refresh/retry auth adalah infrastruktur bersama; tidak diuji lewat jaringan dalam riset ini.

Wrapper: sebelum setiap operasi `loading = true`, `error = null`; error disimpan lalu dilempar ulang; `loading = false` dalam `finally`. `.data` hilang/null hanya dinormalisasi menjadi `[]` untuk daftar; detail dan PUT tidak mempunyai fallback tersebut. Body hasil PUT **tidak dibaca komponen**, hanya keberhasilan promise; tidak ada bukti bentuk receipt atau field sukses server.

## 2. DTO: bentuk yang benar-benar dikonsumsi

Notasi berikut mendokumentasikan shape, bukan menambahkan model ke repo. `unknown` disengaja: wire type/nullability/mandatory backend tidak dapat disimpulkan dari property access. Seluruh JSON schema/jawaban harus dipertahankan; jangan buang field tak dikenal.

```ts
// Nama persis wire. Optional berarti belum terbukti selalu hadir, bukan izin server.
type SurveyEnvelope<T> = { data?: T | null; [extra: string]: unknown };
type SurveyState = "AVAILABLE" | "NOT_OPEN" | "COMPLETED" | (string & {});
type SurveyAudience = "PARTICIPANT_END_OF_PROGRAM" | "MENTOR_END_OF_PROGRAM" | (string & {});
interface SurveyListItem {
  id: unknown;                      // dipakai sebagai nilai pilihan/path ID; scalar wire belum terbukti
  schedule_label?: string | null;    // ?.trim() || "Batch magang"
  is_current?: unknown;              // diuji truthiness, bukan === true
  state?: SurveyState;
  opens_at?: unknown;                // new Date(value), tampil saat NOT_OPEN
  submitted_at?: unknown;            // truthy lalu new Date(value), tampil saat COMPLETED
  type?: SurveyAudience;             // blocker peserta memeriksa exact enum
  blocks_attendance?: unknown;       // blocker memakai truthiness
  [extra: string]: unknown;
}
interface SurveyDetail {
  id: unknown;
  version_id: unknown;
  schema: Record<string, unknown>;   // dokumen SurveyJS, bukan array DTO pertanyaan proprietary
  [extra: string]: unknown;
}
interface SurveyResponsePut {
  version_id: unknown;               // copy detail.version_id tanpa mengganti ke versi terbaru
  answers: Record<string, unknown>;  // model.data; key/value dinamis, bukan question_id/value array
}
type SurveyPutResult = unknown;      // wrapper mengembalikan .data; UI tidak memakainya
```

Untuk Kotlin: simpan `schema`/`answers` sebagai objek JSON utuh; pertahankan scalar JSON ID sampai backend terverifikasi. Jangan mengarang DTO `questions`, `options`, `required`, `start_date`, `end_date`, atau `responses`: tidak ada field top-level demikian yang dibaca wrapper/page.

### Pertanyaan, pilihan, tipe, required

Dokumen `detail.schema` diteruskan langsung ke `new q(schema)`; bundled engine mengumumkan versi **SurveyJS `2.5.36`**. Pertanyaan bukan di-hardcode pada komponen peserta.

| Konsep | Nama schema yang terbukti di engine bundel | Batas |
|---|---|---|
| Halaman | `pages`, elemen halaman `elements`; alias serialisasi `questions` juga terdaftar | Struktur bersarang; bukan hanya satu daftar datar |
| Identitas pertanyaan | `type`, `name`, `title`, `description` | `name` menjadi identitas data model; jangan ganti ke label |
| Pilihan | `choices`, item `value` dan `text` | `text` punya representasi lokalisasi di engine; bukan `options[].label` |
| Wajib | `isRequired`, `requiredIf`, `requiredErrorText` | Wajib kondisional berbeda dari boolean tetap |
| Tampil/aktif | `visible`, `visibleIf`, `readOnly`, `enableIf` | Tersedia pada engine; belum bukti dipakai schema produksi |
| Validasi | `validators`, constraint per tipe | Jangan klaim validasi lengkap hanya mengecek non-empty |
| Pilihan dinamis | `choicesFromQuestion`, `choicesByUrl` terdaftar | Tidak terbukti dipakai. Jangan eksekusi URL arbitrer dari schema pada native |

Tipe yang **benar-benar terdaftar melalui `G.Instance.registerQuestion` di bundel**:
`expression`, `matrixdropdown`, `matrixdynamic`, `dropdown`, `matrix`, `text`, `multipletext`, `checkbox`, `tagbox`, `ranking`, `comment`, `file`, `html`, `radiogroup`, `rating`, `slider`, `boolean`, `imagepicker`, `image`, `signaturepad`, `paneldynamic`.

Ini **kapabilitas library, bukan inventaris formulir produksi atau whitelist backend**. Engine juga punya container/kelas lain; daftar di atas bukan seluruh serializer. Tidak ada bukti pertanyaan produksi berupa skala 1–5, Ya/Tidak, essay, atau daftar tetap tertentu. Native renderer yang hanya mendukung beberapa tipe/aturan **belum parity**. Tipe/aturan yang tidak didukung harus diblokir dengan penjelasan, bukan diam-diam diubah ke text/radio atau dikirim parsial. UI hosted resmi `/dashboard/survey` adalah fallback yang sesuai bukti bila renderer native tidak mampu; jangan menyebutnya URL survei eksternal. Fallback ini rekomendasi integrasi, bukan fitur Android yang sudah dibangun.

## 3. Availability, waktu, batch, role

- Satu survei per batch menurut teks UI. Selector hanya muncul bila `list.length > 1`; label `schedule_label?.trim() || "Batch magang"`, item bernilai `id`. Suffix label: `COMPLETED` menjadi `selesai`, `NOT_OPEN` menjadi `belum dibuka`, lainnya `belum diisi`.
- Pilihan awal **pertama `is_current` truthy**, meskipun belum dibuka/selesai; jika tak ada, pertama `AVAILABLE`; jika tidak ada, elemen pertama; daftar kosong menghasilkan `""`. Jangan mengubah prioritas untuk selalu memilih AVAILABLE.
- Saat pemilihan: bersihkan detail/error, detail hanya di-fetch bila item daftar tepat **`state === "AVAILABLE"`**. `NOT_OPEN`: tampil `opens_at`; `COMPLETED`: tampil konfirmasi + `submitted_at` bila truthy; tanpa timestamp tetap konfirmasi.
- Helper teks default menyebut survei dapat diisi untuk state selain COMPLETED/NOT_OPEN, **tetapi** pengambil detail tetap hanya AVAILABLE. State tak dikenal dapat berujung indikator `Memuat formulir…` tanpa detail; jangan infer closed/expired enum atau treat unknown sebagai editable.
- Tanggal tampilan: `Intl.DateTimeFormat("id-ID", {dateStyle:"long", timeZone:"Asia/Jakarta"})`. Bukan timezone device, tidak menampilkan jam. Tidak ada hitung local pembukaan, countdown, `closes_at`, batas hari ke-N, atau aturan tanggal akhir yang dibaca page. `opens_at` hanya presentasi; status server yang menentukan.
- Daftar kosong: `Survei belum tersedia`; teks pengelola membuka untuk batch pengguna. Gagal daftar/detail: error umum `Periksa koneksi Anda, lalu coba lagi.`; retry memuat ulang daftar dan pilihan, bukan otomatis mempertahankan batch gagal.
- Peserta masuk dari `/dashboard/evaluasi` (Perkembangan), tombol kembali menuju halaman itu. Role peserta dikenali `String(user?.user_type || "").toLowerCase() === "peserta"`.
- Menu/allow-list first-party juga mengizinkan `/dashboard/survey` untuk **mentor**; komponen intern yang sama dipakai, subtitle berbeda. Page tidak menambahkan query/body role dan tidak memfilter daftar ke peserta sendiri. Backend diharapkan memilih berdasarkan sesi, tetapi implementasi backend tidak tersedia. Jangan hardcode mentor menjadi peserta.
- Allow-list tidak memberikan rute peserta ini kepada operator/ppk/supervisi. Layout dashboard menggunakan `isAllowed` untuk redirect ke home. Admin definisi terpisah `/dashboard/pengaturan/survei` untuk PPK/Supervisi; **jangan tambahkan fitur admin ke akun peserta**.

### Kaitannya dengan presensi

`Cx59KQA1.js`: ambil daftar lalu pilih pertama item dengan `blocks_attendance && type === "PARTICIPANT_END_OF_PROGRAM"`; blocked jika ditemukan. Tidak menyaring `state`/batch/tanggal lagi. Error daftar membuat blocker `null` (fail-open UI snapshot; bukan rekomendasi mengabaikan otorisasi backend). Home/riwayat mengarahkan ke `/dashboard/survey`; riwayat mengganti form harian dengan pemberitahuan dan menonaktifkan submit saat blocked. Jangan mengarang aturan "selalu wajib semua peserta"; backend flag adalah bukti yang tersedia.

## 4. Jawaban, submit, update, readback

1. Form dibuat dari schema. Tidak ada penetapan `model.data = detail.answers`/respons lama oleh komponen; tidak ada pengambilan GET `/response`.
2. `onCompleting` menunggu pengiriman `model.data`; `allow` mengikuti hasil. Duplikasi saat request berlangsung ditolak oleh flag `g`.
3. PUT memakai `{version_id: detail.version_id, answers: model.data}`. Jangan mengirim JSON schema, `user_id`, `type`, `schedule_id` pada body tanpa bukti tambahan.
4. Sukses resolve: state lokal sukses, notifikasi `Jawaban survei berhasil dikirim.`, emit close. Parent mengosongkan detail, GET daftar ulang dan menjalankan pemilihan awal ulang. Ini readback **status**; bukan fetch ulang isi jawaban/receipt.
5. Gagal: `allow = false`; error `Jawaban Anda tetap tersedia di halaman ini. Silakan coba kirim kembali.`; model tidak dibuang, flag submit dipulihkan. Tidak ada bukti autosave/local disk, draft API, resume setelah process death, atau antrean offline. Kata "tersimpan di halaman ini" berarti model memory pada implementasi ini.
6. COMPLETED: **`Jawaban tidak dapat diubah.`** Form tidak dirender, detail tidak diambil. Meskipun metode HTTP adalah PUT, tidak ada UI edit/update/resubmit jawaban lama. Tidak ada endpoint PATCH/DELETE response pada wrapper; perilaku pengulangan PUT, idempotensi, version conflict, dan penolakan backend belum diketahui.

Validasi model dan conditional logic dijalankan engine, bukan parser pertanyaan buatan frontend. Tidak ada kontrak kode status 400/403/409/422 yang dapat dipastikan dari caller ini. Jangan klaim PUT berhasil berarti status readback sudah COMPLETED: bila readback gagal, UI snapshot bisa menampilkan error setelah notifikasi sukses. Native perlu membedakan hasil tulis dan kegagalan refresh, tidak otomatis mengirim PUT lagi.

## 5. External vs embedded: bukti admin, bukan aksi peserta

Admin mengirim `PUT /survey-admin/definitions` body `{type, external_survey_id}`; ID ditrim, URL/http/slash/spasi ditolak UI. Petunjuk menyebut **`studio.surveys.io`**, menu `Copy ID` / `Survey IDs`. Jangan menormalkan domain menjadi domain lain.

Teks admin: rekam satu definisi SurveyJS per audiens; batch yang sudah menjawab tetap memakai definisi yang dijawab. Hasil admin membaca `action` (`UNCHANGED`, `RECORDED`), `schedule_count`, `versions_in_use`, `title`, `page_count`, `question_count`, serta warning `validation.unsupported_types`, `empty_choice_labels`, `unknown_conditions`, `duplicate_question_names`. Ini mendukung schema berversi; **tidak mengungkap whitelist tipe backend** dan tidak membuktikan browser peserta berbicara ke vendor.

Tidak ada `window.open`/iframe/external link di komponen peserta yang diinspeksi. Bundel engine mempunyai kapabilitas umum eksternal; hal itu bukan bukti alur eksternal peserta aktif. Efek schema aktual (`choicesByUrl`, media, ekspresi, file handler) belum diketahui karena schema produksi tidak tersedia.

## 6. Fixture sintetis untuk transport seam

**Bukan hasil API. Tidak mengandung akun, jawaban, atau ID produksi.** Nama envelope mengikuti wrapper; scalar string/tanggal/state dipilih khusus fixture. `put_response_stub.data = null` sengaja karena UI mengabaikan body. `list_after_stub` adalah respons mock readback yang diharapkan dalam testcase, bukan klaim backend akan selalu mengembalikan bentuk ini. Tipe pertanyaan contoh `text`/`radiogroup` diambil dari registrasi engine, bukan ditebak sebagai formulir produksi.

```json
{
  "list_before": {
    "data": [
      {
        "id": "SYNTHETIC-SCHEDULE-AVAILABLE",
        "schedule_label": "Batch sintetis aktif",
        "is_current": true,
        "state": "AVAILABLE",
        "opens_at": "2026-01-01T00:00:00+07:00",
        "submitted_at": null,
        "type": "PARTICIPANT_END_OF_PROGRAM",
        "blocks_attendance": true
      },
      {
        "id": "SYNTHETIC-SCHEDULE-WAIT",
        "schedule_label": "Batch sintetis nanti",
        "is_current": false,
        "state": "NOT_OPEN",
        "opens_at": "2027-01-01T00:00:00+07:00",
        "submitted_at": null,
        "type": "PARTICIPANT_END_OF_PROGRAM",
        "blocks_attendance": false
      },
      {
        "id": "SYNTHETIC-SCHEDULE-DONE",
        "schedule_label": "Batch sintetis selesai",
        "is_current": false,
        "state": "COMPLETED",
        "opens_at": "2025-01-01T00:00:00+07:00",
        "submitted_at": "2026-01-02T12:00:00+07:00",
        "type": "PARTICIPANT_END_OF_PROGRAM",
        "blocks_attendance": false
      }
    ]
  },
  "detail": {
    "data": {
      "id": "SYNTHETIC-SCHEDULE-AVAILABLE",
      "version_id": "SYNTHETIC-VERSION-1",
      "schema": {
        "locale": "id",
        "title": "Survei sintetis — bukan formulir produksi",
        "pages": [
          {
            "name": "synthetic_page",
            "elements": [
              {
                "type": "text",
                "name": "synthetic_note",
                "title": "Catatan sintetis",
                "isRequired": true
              },
              {
                "type": "radiogroup",
                "name": "synthetic_choice",
                "title": "Pilihan sintetis",
                "isRequired": true,
                "choices": [
                  {
                    "value": "SYNTHETIC-A",
                    "text": "Pilihan A"
                  },
                  {
                    "value": "SYNTHETIC-B",
                    "text": "Pilihan B"
                  }
                ]
              }
            ]
          }
        ]
      }
    }
  },
  "put_body": {
    "version_id": "SYNTHETIC-VERSION-1",
    "answers": {
      "synthetic_note": "Hanya pengujian lokal",
      "synthetic_choice": "SYNTHETIC-A"
    }
  },
  "put_response_stub": {
    "data": null
  },
  "list_after_stub": {
    "data": [
      {
        "id": "SYNTHETIC-SCHEDULE-AVAILABLE",
        "schedule_label": "Batch sintetis aktif",
        "is_current": true,
        "state": "COMPLETED",
        "opens_at": "2026-01-01T00:00:00+07:00",
        "submitted_at": "2026-01-02T12:00:00+07:00",
        "type": "PARTICIPANT_END_OF_PROGRAM",
        "blocks_attendance": false
      }
    ]
  }
}
```

## 7. Testcases implementasi native (tanpa API nyata)

| Kasus | Verifikasi transport/model/UI yang diwajibkan |
|---|---|
| Envelope daftar | `data` array diteruskan; `data` absent/null menjadi kosong; error bukan daftar kosong sukses |
| Seleksi | current truthy mengalahkan AVAILABLE; tanpa current pilih AVAILABLE pertama; lalu elemen pertama; kosong tidak GET detail |
| Multi-batch | >1 tampil selector; trim label/fallback; memilih jadwal tidak mengirim PUT |
| AVAILABLE | GET detail path dari list.id; pertahankan schema/versi; PUT path dari detail.id |
| NOT_OPEN | tampil tanggal Jakarta; tidak GET detail/PUT; jangan buka karena clock lokal melewati opens_at |
| COMPLETED | tampil timestamp opsional + immutable; tidak form/GET detail/edit/PUT |
| Unknown state | tidak memperlakukan sebagai AVAILABLE; tunjukkan unsupported/error aman pada native; dokumentasikan beda dari spinner snapshot |
| Schema/required | fixture dua elemen; nama/label/value exact; missing required tidak kirim; pilihan kirim value, bukan text |
| Tipe/aturan tidak didukung | blokir native submission/fallback hosted resmi; jangan invent control atau hilangkan elemen |
| Successful PUT | body tepat dua key; version_id sama detail; setelah resolve GET daftar readback; COMPLETED mengunci UI |
| Failed PUT | jawaban tetap memory; error dapat diakses; submit enabled kembali; explicit retry, tidak lost draft |
| Double tap | satu request berjalan; submit kedua tidak menambah request |
| Readback gagal sesudah sukses | jangan otomatis PUT ulang; tampil beda hasil tulis vs refresh; refresh status saja |
| Versi/id tak dikenal | pertahankan scalar JSON; jangan default ke 0/versi terkini; malformed data gagal aman |
| Blocker presensi | truthy flag + exact PARTICIPANT_END_OF_PROGRAM; mentor tidak memblokir peserta; kegagalan pembacaan dibedakan dari status known-clear |
| Role | peserta/mentor saja sesuai menu; tidak mengekspos admin; backend tetap otoritas |
| Transport | HTTP/error/timeout tersampaikan; tidak mencatat token/jawaban; semua pengujian mock, tanpa auth API |

### Eksekusi verifikasi lokal yang benar-benar dilakukan

Node `node:vm` menjalankan **kode asli `DBlD9P47.js`** dengan import/export diganti binding mock di memori, ditambah helper asli `xc/Sc/Cc/wc/Tc/Ec` yang diekstrak dari bundle. Tidak menulis script/test ke repo. Hasil proses **exit 0**:

```json
{"assertions":26,"passed":26,"network_requests":0,"scope":"exact DBlD9P47.js wrapper + BRO8DOYp.js xc/Sc/Cc/wc/Tc/Ec helpers; synthetic mocks; no SurveyJS renderer/backend validation"}
```

Teruji: route/method/body wrapper, null/missing list envelope, data detail/PUT passthrough, error/loading reset, prioritas pilihan awal, empty/multi-batch, label fallback, helper state. **Tidak** teruji: backend, validasi renderer SurveyJS, flow UI browser penuh, HTTP auth, readback server, APK/native. Testcase tabel bukan klaim seluruhnya sudah dieksekusi.

## 8. File offsets dan identitas bukti

Offset berikut **byte UTF-8, 0-based, half-open `[start,end)`**, menunjuk string anchor persis. Nomor baris 1-based. Cari anchor lalu baca konteks fungsi. Byte offsets dihitung dari file lokal, bukan posisi setelah pretty-print.

`frontend-routes.json` punya entri `/dashboard/survey`, name `dashboard-survey`, bundle `BRO8DOYp.js`, `source_offset: 62655`; admin `/dashboard/pengaturan/survei`, bundle `DmaET-jv.js`, `source_offset: 59575`. **Angka source_offset indeks rute disalin apa adanya; jangan menyamakannya dengan byte offset anchor di bawah.**

| File | Baris | Byte anchor | Anchor |
|---|---:|---:|---|
| `DBlD9P47.js` | 1 | `[244,256)` | `listSurveys:` |
| `DBlD9P47.js` | 1 | `[303,313)` | `getSurvey:` |
| `DBlD9P47.js` | 1 | `[360,373)` | `submitSurvey:` |
| `BRO8DOYp.js` | 27 | `[1177241,1177251)` | `v.version=` |
| `BRO8DOYp.js` | 28 | `[1184886,1184908)` | `__name:ˋSurveyˋ,props:` |
| `BRO8DOYp.js` | 28 | `[1185427,1185448)` | `let e=new q(f.schema)` |
| `BRO8DOYp.js` | 28 | `[1185449,1185467)` | `e.onCompleting.add` |
| `BRO8DOYp.js` | 28 | `[1185748,1185760)` | `ye=async e=>` |
| `BRO8DOYp.js` | 28 | `[1185816,1185837)` | `await ge(f.scheduleId` |
| `BRO8DOYp.js` | 28 | `[1187686,1187692)` | `xc=e=>` |
| `BRO8DOYp.js` | 28 | `[1187733,1187743)` | `Sc=(e,t)=>` |
| `BRO8DOYp.js` | 28 | `[1188235,1188241)` | `wc=e=>` |
| `BRO8DOYp.js` | 28 | `[1188296,1188302)` | `Tc=e=>` |
| `BRO8DOYp.js` | 28 | `[1188397,1188403)` | `Ec=e=>` |
| `BRO8DOYp.js` | 28 | `[1188710,1188725)` | `__name:ˋInternˋ` |
| `BRO8DOYp.js` | 28 | `[1188751,1188781)` | `let{listSurveys:n,getSurvey:r}` |
| `BRO8DOYp.js` | 28 | `[1188937,1188968)` | `new Intl.DateTimeFormat(ˋid-IDˋ` |
| `BRO8DOYp.js` | 28 | `[1189060,1189071)` | `g=async e=>` |
| `BRO8DOYp.js` | 28 | `[1189287,1189298)` | `_=async()=>` |
| `BRO8DOYp.js` | 28 | `[1190374,1190399)` | `i(ce).state===ˋCOMPLETEDˋ` |
| `BRO8DOYp.js` | 28 | `[1190796,1190815)` | `schema:i(re).schema` |
| `BRO8DOYp.js` | 28 | `[1191384,1191406)` | `__name:ˋsurveyˋ,props:` |
| `BRO8DOYp.js` | 8 | `[269978,270000)` | `C.addClass(ˋquestionˋ,` |
| `BRO8DOYp.js` | 8 | `[282051,282074)` | `C.addClass(ˋitemvalueˋ,` |
| `BRO8DOYp.js` | 24 | `[798979,799003)` | `C.addClass(ˋselectbaseˋ,` |
| `BRO8DOYp.js` | 24 | `[596526,596549)` | `C.addClass(ˋpanelbaseˋ,` |
| `BRO8DOYp.js` | 24 | `[744570,744595)` | `{name:ˋpages:surveypagesˋ` |
| `BRO8DOYp.js` | 27 | `[979040,979064)` | `C.addClass(ˋradiogroupˋ,` |
| `BRO8DOYp.js` | 24 | `[910304,910326)` | `C.addClass(ˋcheckboxˋ,` |
| `BRO8DOYp.js` | 24 | `[875773,875791)` | `C.addClass(ˋtextˋ,` |
| `BRO8DOYp.js` | 27 | `[947700,947721)` | `C.addClass(ˋcommentˋ,` |
| `BOoHkZ2e.js` | 2 | `[51263,51275)` | `Wo={peserta:` |
| `BOoHkZ2e.js` | 2 | `[53175,53181)` | `Go=e=>` |
| `BOoHkZ2e.js` | 2 | `[53386,53399)` | `isAllowed:e=>` |
| `BOoHkZ2e.js` | 2 | `[62658,62681)` | `name:ˋdashboard-surveyˋ` |
| `Cx59KQA1.js` | 1 | `[167,184)` | `refresh:async()=>` |
| `DmaET-jv.js` | 1 | `[1327,1344)` | `externalSurveyId:` |
| `DmaET-jv.js` | 1 | `[2512,2529)` | `unsupported_types` |
| `DmaET-jv.js` | 1 | `[3283,3309)` | `external_survey_id:B.value` |
| `DmaET-jv.js` | 1 | `[4962,4979)` | `studio.surveys.io` |
| `DmaET-jv.js` | 1 | `[3721,3730)` | `Hanya PPK` |
| `Bdl9iSbj.js` | 1 | `[2656,2674)` | `n=t.public.apiBase` |
| `Bdl9iSbj.js` | 1 | `[2918,2940)` | `timeout:t.timeoutMs??M` |
| `Bdl9iSbj.js` | 1 | `[6237,6251)` | `put:(e,t,n={})` |
| `BugOlWwL.js` | 1 | `[1040,1062)` | `to:ˋ/dashboard/surveyˋ` |
| `C4c648rq.js` | 1 | `[10215,10227)` | `Ue.refresh()` |
| `C4c648rq.js` | 1 | `[11994,12035)` | `Isi survei akhir program terlebih dahulu.` |

Anchor tabel menampilkan karakter backtick sumber sebagai `ˋ` hanya agar tabel Markdown tidak rusak; isi source tidak diubah.

### SHA-256 berkas bukti

| File | SHA-256 |
|---|---|
| `DBlD9P47.js` | `c20b58f45c00dddd7a238c7a13ae5ffa8be18b001927a8ac0c69ca599a35670c` |
| `BRO8DOYp.js` | `802fef25ade9dc0221afb70ebaee6e89a81b086b0acbd4b695de82aeb32101db` |
| `Bdl9iSbj.js` | `e31a4801562d442f6789e811abb5bdf156914b42cedbdb954386f30f6a0b78df` |
| `Cx59KQA1.js` | `b66d22a676a521f5121cf9daf7872d2181c40c6afb51070e39099f39a1b4819d` |
| `DmaET-jv.js` | `8bacaff7121abc573753daaf04ab58565ddedf34a1037c280649b65a3ad1504a` |
| `BOoHkZ2e.js` | `19e8e2a91fb41a4b8c4e592036e2b0ede9e621b7608cdacfb0b8032a17533b58` |
| `BWVb7Dpn.js` | `71300d48f3ae63c070153378cb2afb065e5d4073b91adcaa60b3c962c93bf185` |
| `BugOlWwL.js` | `ee164e0f6ef788effc420633be2e72d52601824f77375d2890456993b317c3bb` |
| `C4c648rq.js` | `e8073c0f452e09b4c3e15ebcdd90aa9ce0fc3f4af6b0bbdf2cf60616cd160686` |
| `../frontend-routes.json` | `82eec77644e3ee34bf54bb1fc8801d8fc7c6c58e145dc13cbfc8feeb7f79266b` |

## 9. Keputusan integrasi dan sisa gap

- First-party list/detail/PUT/status-readback sudah terbukti pada source consumer; implementasi repositori native dapat memakai seam transport tanpa endpoint vendor baru.
- Jangan klaim seluruh fitur formulir native setara sebelum schema produksi yang berizin tersedia dan tipe/conditional/validasi sebenarnya diuji. Dokumen ini tidak mengarangnya untuk menutup gap.
- Jawaban sesudah selesai hanya status immutable pada UI; tidak ada dasar membuat editor/update/readback jawaban.
- Sumber kebenaran availability/audience/version tetap server. Integrasi presensi mengikuti flag first-party; bukan tanggal/aturan ciptaan klien.
- Belum terverifikasi: shape/error/status backend, format dan nullability ID, daftar schema produksi, dukungan jenis/kondisi backend, aturan closed/expired, timing server, efek PUT ulang/version conflict, network eksternal yang mungkin ditentukan schema. Butuh bukti resmi/schema terotorisasi, bukan submit QA ke produksi.

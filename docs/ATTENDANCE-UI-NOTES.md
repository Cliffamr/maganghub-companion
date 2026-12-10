# Native attendance UI notes

## Ownership

Forms own only `AttendanceActivity.kt`, `HistoryActivity.kt`, and `NativeAttendanceInstrumentationTest.kt`. `NativeUi`, repository/models/policy, manifest, resources, and build remain owned by other agents.

## Official visual reference

The native screens follow the supplied official MagangHub references and contract tokens:

- page `#e9eef5`; white cards; border `#dce5f3`; radius 18dp
- ink `#101828` / `#132252`; muted `#667085`; primary blue `#0759D8`
- 16sp body; 20sp card title; 30sp history heading
- Indonesian labels: `Tambah laporan · [server date]`, `Kehadiran`, `Uraian aktivitas`, `Pembelajaran yang diperoleh`, `Kendala yang dialami`, exact confirmation text, `Batal`, `Simpan dan Kirim`
- history uses official title, subtitle, account-backed date rows, status labels, and detail navigation; no sample rows or screenshot dates ship in release

## Behavior boundaries

- Repository calls run off the main thread and are lifecycle guarded.
- No session means explicit login/error state; the only login action starts `LoginActivity`.
- Attendance submission requires fresh repository snapshot, policy validation, real GPS, exact confirmation, review dialog, and one explicit `Kirim` tap. No lifecycle/background/test submission.
- GPS uses `LocationManager` GPS provider, explicit runtime consent, current-fix callback, 12-second timeout, mock rejection, finite coordinate/range checks, and monotonic age <=60 seconds. No fallback coordinates.
- Draft/revision status is read from the repository snapshot. Status is locked for revision; repository owns actual endpoint/body rules.
- Rotation retains only current form inputs in `Bundle`; no form text, coordinates, token, or PII is persisted or logged.
- Network/timeout uncertainty is shown as uncertain and directs the user to check history before retrying.

## Verification limitation

Android SDK/JVM are intentionally unavailable in this workspace. Parent CI must compile, lint, run instrumentation, and perform real emulator screenshots. No runtime or test pass is claimed locally.

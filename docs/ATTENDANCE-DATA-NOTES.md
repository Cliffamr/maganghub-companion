# Attendance data/policy milestone

- Read `docs/NATIVE-REVISION-CONTRACT.md` and official audit sources `C4c648rq.js`, `BRLUDiND.js`, `Cx59KQA1.js`, `Cpr9fSlH.js`, `BqkMX722.js`, `DBlD9P47.js`.
- Official participant flow confirmed: `/users/me`; `/surveys`; `/attendances` and `/daily-logs` scoped by own `/users/me.id`; PRESENT create uses `/attendances/with-daily-log`; DRAFT/NEEDS_REVISION uses `PUT /daily-logs/{id}`; revision keeps attendance status.
- First RED tests created before production files: `app/src/test/java/dev/kalane/maganghub/AttendancePolicyTest.kt`, `app/src/test/java/dev/kalane/maganghub/AttendanceRepositoryTest.kt`.
- Tests contain no credentials, live login, fixture account, live POST, or mutation. Repository tests require injected `AttendanceTransport`.
- Local RED execution blocked: no `java`, `javac`, `kotlinc`, Android SDK, `adb`; no Gradle download/build performed. Parent CI must run RED/GREEN.
- Production scope remains only `AttendanceModels.kt`, `AttendancePolicy.kt`, `AttendanceRepository.kt`; no edits to `OfficialApi.kt`, `SessionVault.kt`, `NativeUi.kt`, form/history, build, or manifest.

# Test evidence ledger

## Android native UI baseline — RED observed

- Commit: `889de06a0104fcca1364d74116650a61404070f8`.
- GitHub Actions: https://github.com/Cliffamr/maganghub-companion/actions/runs/48464535708
- Real emulator: Android 15 / API35 x86_64, emulator-5554.
- Command: `gradle --no-daemon connectedDebugAndroidTest` on isolated empty Activity baseline.
- Actual output: `Starting 2 tests on emulator-5554 - 15`.
- `nativeRustLibraryEvaluatesUnconfiguredStateSafely` failed `java.lang.AssertionError: Rust JNI bridge is not implemented`.
- `nativeHomeLaunchesWithoutLoginOrNetwork` failed `java.lang.AssertionError: Native status view must exist`.
- `Tests on emulator-5554 - 15 failed: There was 2 failure(s).`
- These expected failures establish the missing-feature baseline; they are not a successful product smoke test. Full JNI/UI GREEN still required after implementation.

## CI setup failure — separate from product RED

- Initial run `48462082856` failed in `android-actions/setup-android@v3` because default package `tools` no longer exists. Fixed workflow to install `platform-tools` explicitly; subsequent SDK setup succeeded.
- Run `48462418489` was canceled after diagnostic `adb` commands waited on the already-stopped emulator. Subsequent workflow bounds diagnostic commands and collects evidence while emulator is active. No feature success inferred.

## Disk guard RED → GREEN

- `python3 -m unittest discover -s scripts -p 'test_disk_guard.py' -v` first failed two tests with `Disk capacity guard is not implemented`.
- Implemented `has_capacity` rejecting free bytes below `1073741824`.
- Same command passed `Ran 2 tests ... OK`.
- Source-safety regression checks for manifest/backup/exported components are separate static checks, not runtime Android behavior.

## Rust and policy GREEN

- Parent ran `cargo test --all-targets --locked`: 8 contract tests passed, 0 failed; `cargo fmt -- --check` and `cargo clippy --all-targets --locked -- -D warnings` passed.
- Alarm-dispatch RED: run `48468948610` reported 3 failures because `AlarmDispatchPolicy` was missing.
- Policy GREEN: run `48470720198` reported `OK (11 tests)`.
- Authenticated server-clock RED: run `48471564602` reported `Tests run: 15, Failures: 4` for missing `ServerClockPolicy`.
- Server-clock GREEN: run `48473220933` reported `OK (15 tests)`. Includes server timezone/date rollover and invalid/stale/reboot rejection; no device clock dependency.
- Full Android run `48475205372` at revision `d613ad0`: Rust host checks, Android ARM64/x86_64 libraries, Kotlin compilation, JVM unit tests, lint and APK assembly passed. Instrumented emulator phase was still running at this ledger update; do not infer a passed runtime from assembly.

## Official-style native revision — current evidence

- UI source replaces rejected linen/cacao design with official-reference native dashboard/form/history and first-party launcher assets. Screenshot equality is not yet verified.
- Source regression RED: `test_native_revision.py` rejected old primary WebView action/launcher/palette; after revision full Python suite reports `Ran 10 tests ... OK`.
- Attendance policy RED: run `48485105805`, revision `4424fb2`, isolated implementation omitted: `Tests run: 22, Failures: 7`, expected missing `AttendanceSnapshot`/`AttendancePolicy`; prior 15 tests passed.
- Attendance policy GREEN: run `48486127178`, revision `081cc8f`: `OK (22 tests)`.
- Android run `48486123183`: Kotlin failed missing `openSettings` and shadowed calendar click parameter. Not emulator/SSO failure.
- Android run `48486733251`: production APK assembled, instrumentation compilation failed missing `java.io.File` import. Fixed in `4f8e077`; next run `48487339107` must be inspected.
- No live attendance submitted, no test credentials, no fixture identities bundled in the APK. Fixture screenshots exist only in instrumentation and must be labeled as fixture evidence.
- Hardening RED: `48488758129`, 32 JVM tests, 5 failed for malformed schemas, cross-account/partial page, holiday, concurrent write, missing draft ID. No live APIs.
- Hardening GREEN: `48489346534`, revision `c0e31c6`, downloaded JUnit XML totals **32 tests, 0 failures, 0 errors, 0 skipped**. Strict own-record IDs/holiday/survey schema, bounded complete pagination, process-wide manual-write guard, session/write serialization.
- Full run `48489442378`: build/lint passed; emulator API35 booted after deleting disposable runner NDK. Actual `realExactAlarmDispatchesFromBackgroundAndSnoozeStopsSound` passed. Next test process was SIGKILLed after cleanup revoked exact-alarm access; no UI screenshots produced. Removed in-process permission revocation in `ec55fad`, run `48490996242` pending. Do not call that complete emulator GREEN.

## Emulator GREEN — official-style revision

Run `48492684519`, source `31f7042`:
- Source Python checks10, Rust host8 plus fmt/clippy, Kotlin/JVM32, lint, APK assembly all passed.
- Actual Android15/API35 x86_64 emulator: downloaded XML reports **21 tests, 0 failures, 0 errors, 0 skipped**. Includes JNI, UI navigation, native form/history no-WebView, rotation guard, vault encryption, notifications, exact AlarmManager dispatch and snooze/stop.
- Signature and ZIP16KB native alignment verification succeeded in the same run.
- Actual screenshot files `native-home.png`, `native-home-fixture.png`, `native-attendance.png` downloaded and inspected. Fixture profile/report are instrumentation-only, not live accounts.
- Visual review: official page/card/form hierarchy and colors reproduced, not pixel-identical. Native system sans and custom outline icons differ from browser. Bottom-nav text centering adjusted in `8129e20`, final rerun `48494469963` pending.

## Scheduled reports and placement-zone revision

- Auto-submit repository RED `48503916275`:35tests,3expected failures for missing scheduled-only consent guard; subsequent `48504511511`:35prior tests passed, new timing test failed as expected.
- Policy RED `48504991971`:41tests,6expected missing new policy/model failures. Emulator RED `48505361626`:6tests,6expected missing UI/store/runtime failures. No live mutations.
- Integrated auto-submit JVM GREEN `48508454040`, source `a67627c`: downloaded XML **43tests,0failures,0errors,0skipped**.
- Auto-submit full GREEN `48509451106`, source `35dc680`: downloaded emulator XML **30tests,0failures,0errors,0skipped**, build/lint/signature/16KB alignment passed. Screenshot `native-auto-submit.png` retained. This run predates placement-timezone change.
- Placement timezone RED `48511549063`, source `abda8e9`:46tests,3expected failures for missing PlacementTimePolicy,43prior tests passed. Placement conversion preserves server instant, zone derives only from own internship province/regency; final integration/runtime verification pending.
- Old read-only review's missing `showBackgroundEducation()` was resolved in `a67627c` by the existing permission flow.
- Native editor contract RED `48515423085`, source `1a86dcb`: two expected failures reproduce ISO internship dates and absent optional participant status locking an otherwise current valid report. First-party `BRLUDiND.js` uses validated date prefixes and optional participant status. This is a confirmed source mismatch, not an authenticated diagnosis of the user's account.
- Integration run `48517081802`, source `c0a4dae`: **49 tests, 2 failures**; the editor and placement tests pass, new existing-ABSENT and pre-dispatch cancellation uncertainty assertions fail as expected.
- JVM GREEN `48519057090`, source `49fd9d0`: downloaded nine XML suites total **49 tests, 0 failures, 0 errors, 0 skipped**. Distinct pre-dispatch cancellation is definitely unsent; transport/post-dispatch ambiguity still requires readback. Existing attendance cannot become a duplicate new report. Placement cache invalidation and receipt-time anchors corrected; native runtime verification still pending.

- Empty-versus-submitted repository RED `48520113922`, source `b590488`: **51 tests, 1 expected failure** on the generic submitted-report error message. The verified empty current-day report with ISO profile dates and absent optional status already passes. Source correction preserves existing text and gives an explicit read-only explanation; GREEN `48520890639` and focused native input/placement run `48520896110` pending.

- Empty calendar navigation RED `48521149307`, source `b5d8c9a`: real API35 emulator **1 test, 1 expected failure**, `Empty calendar day 2026-12-11 must launch AttendanceActivity`. Added click navigation for all in-month days; repository still enforces account/date/new-versus-revision guards. No late-report permission inferred from a hollow calendar marker.
- Empty-versus-submitted JVM GREEN `48520890639`, source `d34f139`: downloaded XML **51 tests, 0 failures, 0 errors, 0 skipped**.

## Full revision 0.3 — verified artifact

- Source `3d608fbfd2e47c8977309400be2f8b076131f17b`, full run `48522531697`, job `149068719508`: success. Python10, Rust8 plus fmt/clippy, JVM51, emulator40, APK assembly, signature and ZIP16KB native alignment all passed.
- Downloaded emulator XML: **40 tests, 0 failures, 0 errors, 0 skipped**. Includes actual keyboard entry in three native fields for ISO period/absent-or-null optional participant status, submit denied without GPS, empty calendar navigation, placement instant/date rollover/cache invalidation/cancel old consent, scheduled-job enqueue/cancel without dispatch.
- Full-run JVM HTML reports51tests/0failures/0ignored; separate exact-production-code run `48520890639` downloaded XML51/0/0/0. Lint XML:0errors/0fatal/122warnings. This is not a claim of no bugs.
- Focused run `48520896110` had12tests/1failure: input and all6placement cases passed, login Activity monitor timed out. Full run subsequently passes all40 including that login test; the isolated failure is retained, not hidden or counted as full GREEN.
- Actual screenshot `native-attendance-iso-input.png` shows typed fixture text, checked confirmation and disabled submit; keyboard leaves only the lower field visible. All-three-field input/no-GPS assertions are backed by instrumentation, not inferred from screenshot. `native-auto-submit.png` shows native unauthenticated template UI. These are not live-account evidence.
- APK `magang-pengingat-0.3.0-test.apk`:4238396bytes, SHA256 `96d299ae2b57551a4afb0e46807513214dbf424c61e2ae252f90025c11fd8400`.
- APK Signature Scheme v2 certificate SHA256:0.2=`876487e5e371376cac35bad2ac6384d28e6a57133b23a5eb4375676ed68f34c6`;0.3=`eb62900fb49fc07022467f2272cbedb3ac2bd80591b88a43087fbf0413578b39`. Certificates differ. Uninstall/reinstall loses local session/preferences/templates, not official server records; stable production signing remains needed.

## Private prerelease readback

- Final independent read-only review `deleg_0d1b7e39` found no new security/logical blocker on `49fd9d0..3d608fb`. This is static review, not live-account verification.
- Published private prerelease `v0.3.0-test`, tag target `3d608fbfd2e47c8977309400be2f8b076131f17b`: https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.3.0-test . Readback confirms `isDraft=false`, `isPrerelease=true`, APK/checksum/status/screenshots present.
- Downloaded the published APK again; actual SHA256 matches `96d299ae2b57551a4afb0e46807513214dbf424c61e2ae252f90025c11fd8400`,4238396bytes. Previous test releases retained.

## Reference UI and notification revision — in progress

- History policy RED `48530775113`, source `3680c04`:54JVMtests/3expected missing period/status implementations; previous51pass. Repository period RED `48531693362`, source `ea1f7e1`:55tests/1expected missing historySnapshot, period/status3tests now pass.
- Location pure-policy RED `48532422439`, source `5e428d8`:65tests/11failures,10expected missing location-policy assertions plus already-known history repository assertion.
- Detail native RED `48532428936`, same source: API35 emulator7tests/6expected failures for wrong title, missing actual pending/rejected badge, editor/GPS leakage, missing full static labels and hardcoded denied heading. Unknown approval test passed. No live credentials, locations or attendance mutations.
- Official cross-month calendar UI RED `48534175561`, source `4b93283`: dispatched; inspect actual outcome before implementing HistoryActivity.
- First-party notification audit finds Web Push browser/VAPID subscription only, not a native FCM token API/universal inbox. `/users/announcements` and own review GETs permit explicit read-only polling, not a claim of all backend events or instantaneous delivery.
- Official period UI RED `48534175561`: API35 emulator1test/1expected failure, missing `HistoryActivity.renderHistorySnapshot` hook. No UI implementation inferred from the period repository.
- Scheduled-result visibility RED `48534550842`: emulator4tests/2expected failures, actual posted2004 used `connection_status` importance2 instead of required4. Existing reminder/alarm fallback delivery passed. Source moves result to a new HIGH channel rather than trying to upgrade immutable old channel settings.
- Review store/opt-in RED `48535187691`: emulator12tests/12expected failures,11missing store +1missing opt-in UI. No production store implemented before this observation.
- Review repository RED `48536107024`:75JVMtests/20failures;10known missing location policy +10missing read-only review monitor. Existing55 pass, including new period-backed history.
- Notification transition policy RED `48536460016`:85JVMtests/30expected missing-implementation failures;10policy +10review repository +10location.
- Native notification routing/scheduler RED `48536465434`:API35 emulator6tests/6expected failures;4missing review renderer +1missing explicit settings opt-in +1missing independent scheduler. App/test compilation passed; these were assertion failures, not SDK/setup errors.

## Reference revision — partial GREEN

- Source `c3c8075`, focused run `48538697206`: downloaded API35 emulator XML **11tests,0failures,0errors,0skipped**. Seven detail/location-state tests plus four actual system-notification delivery tests passed. This proves static native report content/no GPS/editor controls and correct location permission/provider text; not real GPS acquisition on the user's phone.
- Integrated monitor source `4f72b33`, runs `48539764168`/`48539769311`: compilation failed because shared official HTTP transport was private to its source file. Changed visibility to internal, without adding a new transport or dependency.
- Source `1d76bd3`, JVM run `48540520014`: **86tests,1failure** on the deliberately added official ISO review-date regression;85other cases pass, including all10location-policy and review notification tests. Parse validated date-only/ISO values while preserving the calendar prefix; do not convert report dates through device timezone.
- Source `4d1b220`, JVM GREEN `48541115875`: downloaded XML totals **86tests,0failures,0errors,0skipped**. Includes real permission-state policy, read-only monitor pagination/ownership/privacy/announcement parsing, ISO review dates and transition-policy tests. Android notification delivery remains separately verified; JVM GREEN is not proof of live push or real GPS.

## Pending device/provider evidence

- Pixel-identical browser/native rendering remains unproven and is not claimed; UI follows official reference with Android-specific permission copy/system font/icons.
- Real-account user-driven SSO/local credential consent, process restart and background refresh.
- Real-device battery policy, Doze, reboot, sound/DND/exact permission revoke and date/time transitions.

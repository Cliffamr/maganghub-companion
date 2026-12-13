# Test evidence ledger

## Sesi native0.7.1

- Source `cfdb19bde5db268ba3f1fba3925bdd55f0ac698a`, full49108779151 attempt1 completed/success; parent artifact XML196JVM+225native0failure/error/skipped, tepat19renewal native; release **OK (57 tests)**.
- Public0.7.0 to0.7.1 encrypted replacement seed/verify masing-masing **OK (1 test)** dengan adb install-r; sesi, template, draf dan preferensi bertahan. Platform CookieManager scope/rotation diuji cookie sintetis;19tes renewal juga mencakup pemilik/role/logout/CAS/concurrent/missingcookie/profiltimeout/survey retainedtoken/pendingexpiry/latestcookie dan draf/jadwal.
- Python15/Rust8/fmt/clippy lulus; lint151warning masing-masingdebug/release0error/fatal. Signer tetap, apksignerv2/ZIP+ELF16KB lulus. Manifest nyata0.7.1/code13nondebuggable/nobackup/nocleartext. APK SHA256 `8c63706267a058c8aaf93fd648e7578472071793c9d146add90d4ce36badc7f9`.
- RED dan koreksi sebelumnya dipertahankan dalam DELIVERY-GATE0.7.1: missingrenewal14/policy2; review2/16; guardnull14regressions; fixtureowner1; pendingexpiry1/19; latestcookie1/19. Final reviewdeleg_a1335452PASS statis. Bukan SSO/provider acceptance pada HP nyata; tidak ada transaksi produksi, tidak ada matrixUI baru.

## Combined reference UI and native night mode0.7.0

- Fully tested source `695464ead6d2628f7316f9566a55cb89238a551e`, version0.7.0/code12. Audit/follow-up003 describe approved scope, RED and superseded failures; no intermediate public APK.
- RED48801432274:11tests/8 expected assertion failures/0errors/0skipped, before UI/theme implementation.
- Full https://github.com/Cliffamr/maganghub-companion/actions/runs/48812686406 attempt2:194JVM +206native/0fail/0error/0skipped; release38testsPASS; public0.6.2 replacement seed1/verify1PASS without uninstall. Attempt1 focus/input failures retained; same source and unchanged assertions rerun on a fresh runner.
- Matrix https://github.com/Cliffamr/maganghub-companion/actions/runs/48812961361:10actual light/dark configurations,224fixturePNGs; narrow/ordinary/tablet/font200%/IME/scroll-end native controls and dialog checked.
- Python15, Rust8/fmt/clippy, signed JNI ARM64/x86_64, APKsignaturev2 and ZIP/ELF16KB alignmentPASS. Lint151warnings eachdebug/release,0error/fatal.
- Actual APKmanifest0.7.0/code12/non-debuggable/noAndroidbackup/nocleartext; signer unchanged from0.6.2. APK SHA256 `8b04776b8c83d63fdd897ef8daa36d8d348f74598e5ca7d1f6db9aea603bc4ae`.
- Full four-block UI gate: `anti-slop/delivery-003-2026-12-11.md`; native/provider/API26/OEM/TalkBack limits remain explicit.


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
- Source `4d1b220`, JVM GREEN `48541115875`: downloaded XML totals **86tests,0failures,0errors,0skipped**. Includes real permission-state policy, read-only monitor pagination/ownership/privacy/announcement parsing, ISO review dates and transition-policy tests. JVM GREEN is not proof of live push or real GPS.
- Source `1d76bd3`, monitor-focused emulator GREEN `48540524469`: downloaded XML **18tests,0failures,0errors,0skipped**. Actual posted Android notifications/channel/privacy; click routes for strict dates and safe fallback; distinct IDs survive String.hashCode collisions; dedupe persistence, partial retry, account/generation/logout guard, explicit monitor opt-in independent of attendance reminder. No real push/provider event or account mutation used.
- Integrated full run `48542436860`, source `79cb653`: Kotlin compilation failed on nullable `LocalDate` cursor in HistoryActivity; fixed explicit cursor type in `460e32a`. No final APK inferred.
- Independent notification review `deleg_0d4a9615` found stale-session notifications, concurrent snapshot rollback and unknown-state baseline erasure. Regression RED `48543741505`:88JVMtests/1expected missing complete-check gate. Emulator RED `48543746860`:18tests/2expected failures (old-session click and unknown→old-approved duplicate); the official period UI test passed and produced `official-history-fixture.png`, inspected for full cross-month range, symbols/legend and selected date without clipping. Source `2ee570a` adds generation-bound click guards, complete-check serialization separate from SESSION_LOCK, and preservation of known state during unknown responses.
- Independent GPS/lifecycle review `deleg_6c3d5f6c` found remaining permission-after-submit, uncancelled GPS, main-thread session-lock contention and pre-load rotation/draft restoration risks. Emulator RED `48547487312`, source `828cb9c`:8tests/6expected failures; permission/draft/confirmed-GPS/main-thread issues reproduced without API submission or provider-injected GPS. Source `ecb30b8` blocks permission callbacks while submitting/readonly, cancels GPS after confirmation, reloads authoritative detail, moves session checks off main, and restores typed text only from a loaded snapshot. GREEN pending; no claim that real-device GPS acquisition is fixed.
- Gate JVM GREEN `48545488880`, source `2ee570a`: downloaded XML88/0/0/0. Security emulator `48545494728`:18tests/1failure on visible notification count; old-session click and unknown-state duplicate regressions now pass. Inspect extra system notification identity before changing assertions.
- Account-switch notification RED `48546173789`, source `cbd4e95`:2tests/1expected failure; changing credentials left prior-account notifications visible. Source `5f2bd13` invalidates review baseline/notifications and generation when replacing existing different credentials; identical credentials retain state. Follow-up `48547860058`: account-switch2tests pass, review-render count test still failed (4expected/5observed).
- Diagnostic run `48549589575` proves the extra notification is Android-generated `(ranker_group, flags1808, title null)`, alongside exactly four distinct `review:<sha256>` children with flags16 and the expected titles. Test now excludes only `FLAG_GROUP_SUMMARY` from child counts; tag identity, collision, exact-title and click assertions remain unchanged. This is a measurement correction, not fabricated delivery success.
- Lifecycle follow-up `48548890269`, source `ecb30b8`:15tests/1failure; all permission-after-submit, GPS cancellation, main-thread launch, restored server/typed draft and detail cases pass. Remaining failure marks an unauthenticated empty-profile response as loaded. `4c514fc` requires a nonempty profile for the loaded marker.
- Full run `48551405756`, source `43cb94c`: Python10/Rust8/JVM88 pass, lint0errors/121warnings, application/test APK assembly pass; emulator **83tests,1failure,0errors,0skipped**. Sole failure: login Activity monitor2sec. Logcat proves LoginActivity reached CREATED/RESUMED after cold WebView startup (~2.5sec); final test waits up to8sec and explicitly closes LoginActivity. No navigation assertion removed. Signature/alignment stage skipped due failed emulator, so this APK is not released.
- Final focused lifecycle review `deleg_4df20998`: notification fixes passed; two remaining lifecycle issues reproduced by `48552747870` source `f42aea8` (empty-profile snapshot preventing retry and restored draft marker lost during another loading/rotation). That run10tests/3failures includes a2sec launch-budget failure; logcat proves Activity RESUMED while session lock remained held. Keep lock-held assertion but allow8sec device startup with15sec lock bound. Source `ba1dd82` fixes the two lifecycle defects; full run `48554800115` pending.

## Full revision 0.4 — verified artifact

- Exact source `ba1dd82977572b7f4f6a2b8d23fc193619b68613`, full run `48554800115`, job `149181034941`: success. Fresh Actions readback confirms completed/success at that SHA. Python10, Rust8 plus fmt/clippy, Android ARM64/x86_64 builds, APK/test APK compilation passed.
- Downloaded JVM XML: **88 tests, 0 failures, 0 errors, 0 skipped** (14 suites). Downloaded Android15/API35 emulator XML: **85 tests, 0 failures, 0 errors, 0 skipped**. Includes calendar reference UI, read-only detail, location/lifecycle/repeated-rotation/login-retry, notification permissions/channel/actual posting/routes/dedupe/account switch and prior scheduled-report safeguards. These are fixture/device-emulator results, not live-account mutations.
- Lint XML: **0 errors, 0 fatal, 121 warnings**. APK Signature Scheme v2 verification and ZIP16KB native alignment passed in the same job. Final focused static review `deleg_23a3a33c` reports both last lifecycle fixes resolved, no concrete blocker within scope; notification review `deleg_4df20998` also passed.
- APK `magang-pengingat-0.4.0-test.apk`: **4271164 bytes**, SHA256 `fff6b2e18b7c63a53785868e22c42864ba680f4b93e4772020515ff62cda1884`.
- Signature v2 certificate SHA256:0.4=`1b4e68d33d176e8e5b129a69fd4cab577fcf063e0cf5167a83afc9f678360bf8`, different from0.3=`eb62900fb49fc07022467f2272cbedb3ac2bd80591b88a43087fbf0413578b39`. Do not promise in-place upgrade. Uninstall deletes local session/preferences/templates, not official MagangHub records. Production stable signing remains unimplemented.
- Final run contains no screenshot PNG assets despite successful tests; do not claim final screenshot capture. Earlier fixture screenshots at `43cb94c` document the unchanged history/detail presentation only. The final test run, not those screenshots, verifies last lifecycle changes.
- Source scanner found no newly added literal credential assignments, unsafe WebView proceed/JS interface, native-FCM/subscription transport or tracked private artifacts; this bounded static scan is not a comprehensive security guarantee. Database/storage untouched.

## Private prerelease 0.4 — publication readback

- Published private prerelease `v0.4.0-test`: https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.4.0-test . Fresh readback: `isDraft=false`, `isPrerelease=true`, tag ref exactly `ba1dd82977572b7f4f6a2b8d23fc193619b68613`.
- All four assets downloaded again and byte-compared against local deliverables: APK, SHA256SUMS, STATUS-UJI.txt and RELEASE-NOTES.md match. Published APK4271164bytes/SHA256 `fff6b2e18b7c63a53785868e22c42864ba680f4b93e4772020515ff62cda1884`. Installation/data-loss warning is included in both published status and release notes. Previous0.1/0.2/0.3 prereleases remain listed.

## Scheduled-holiday reference — source revision after 0.4

- New user reference: selected13December2026 displays `Hari Libur`, `Hari libur: Jadwal libur posisi (Minggu)`, `Sumber: Jadwal libur posisi`, `Pengisian: Kehadiran dan laporan harian tidak perlu diisi.` Inline detail has no editor, GPS or submit action. First-party `DMQt-WWd.js` independently confirms scheduled-weekday wording and separation from official holidays.
- RED `48568526876`, source `c881ec5`: downloaded API35 emulator XML **5tests,3expected failures,0errors,0skipped**, each missing holiday reference fields. Tests for unscheduled Sundays and stale sessions already pass. No account/API/GPS/submission used.
- Minimal source fix `832e09d` selects holiday cells inline, refreshes selected state, renders scheduled weekday/source/pengisian, removes report CTA for holidays. Ordinary empty-day navigation remains unchanged. Official holiday dates use generic verified-source wording because current snapshot stores dates, not holiday names/scope/justification; no national-holiday label invented.
- GREEN `48569841154`, source `832e09d`: emulator **7tests,0failures,0errors,0skipped** (five holiday cases plus official-period and empty-day navigation). Python10 safety tests pass. Initial screenshot captured before scrolling settled; not used as proof of the full detail card.
- Final screenshot/test capture `48571124395`, source `5383a5f`: downloaded emulator XML **7tests,0failures,0errors,0skipped**. Actual `scheduled-holiday-reference.png` inspected: complete selected13December detail, weekday/source/pengisian all visible without clipping. Fixture only, not live-account evidence. Pixel identity not claimed.
- Changes pushed to main. No new APK release built/published; `v0.4.0-test` remains the prior exact tested artifact and does not contain this change. Full product CI is required before a new release.

## Participant feature parity — integration not yet released

- Scope follows participant route callers, not every shared service method. Four first-party contract documents `PARITY-*` record curriculum/evaluation, allowance, surveys and the participant inventory. User explicitly selected all-native surveys; no survey WebView/browser fallback. Mentor payment submission/cancellation and operator decisions are not participant actions.
- Announcement repository RED `48579574993`, source `94c27e8`:94JVMtests/6expected missing-repository failures; previous88passed. GREEN `48580575244`, source `e1b2ab0`: workflow success. Native announcement RED `48580580864`:3missing-screen failures; follow-up `48583361468` failed2reflection name lookups, not navigation. Typed access retained every assertion; combined run later passed.
- Native navigation RED `48584753245`, source `3ca7f80`:6tests/3expected missing progress/account/feed failures. Own-warning repository RED `48583816126`:106JVMtests/12failures overall, five owned missing-Home failures; other feature RED failures separate. Shared Home fixed at `b9733ab`; unique QA ref run `48592132627`: downloaded emulator XML9tests/0failures/0errors/0skipped (Home3/navigation3/announcements3).
- Exact source `c814a2a`, run `48590189743`: downloaded JVM XML165tests/0failures/0errors/0skipped. This is not full product/emulator verification. Includes curriculum8/evaluation12/allowance11/survey15/resignation18/guide2/own-home5/announcements6 plus prior policies.
- Guide runtime `48589293226`, source `a5103f9`: downloaded emulator XML2tests/0failures/0errors/0skipped. Native offline search/highlight/topic navigation/full manual/image zoom/PDF paging; exact published participant text/version2026.10.03 and28public images hash-verified in packaged asset. SAF document-save and API26 device behavior not automatically verified; no invented manual content.
- Independent shared review `deleg_c892c26d` rejected five issues: numeric announcement IDs, verified profile discarded on optional Home failure, missing severity/read-state, warning dismissal, ignored partial-warning metadata. New tests at `6dd211e` reproduced three JVM domain failures (`48596563236`:169tests/3failures) and two native missing-behavior failures (`48596571829`:8tests/2failures).
- Corrections `dfa0987`: normalize integral numeric announcement IDs; retain verified profile independently of Home failure; severity/counts and account/fingerprint-local seen state only after >=50% visibility; warning dismissal scoped by account/rule/content fingerprint; incomplete warning lists become unknown, not verified empty. JVM GREEN `48598114966`: downloaded XML169tests/0failures/0errors/0skipped. Native follow-up `48598121023`:11tests/1failure because reflection selected a synthetic accessor with wrong argument count; replaced with typed invocation, no behavior assertions removed. Visibility persistence test added separately.
- Existing review monitor also rejected numeric IDs. Added genuine RED `48599954542`: one failure in `numericAnnouncementIdsDoNotDisableTheEntireReviewMonitor`; remaining suite passed. Minimal monitor correction `24c0dfd`, full verification `48600620310` running. First full parity attempt `48599296417` at `d42ef1a` predates last monitor/test corrections; do not combine distinct SHAs into a final success claim.
- Workflow dispatch must be pinned to unique immutable QA refs; parent Home dispatch `48587135388` unexpectedly yielded Resignation testcase XML. It is not Home evidence. Replacement `48591051776` on unique QA ref correctly reproduced3missing-Home UI assertions. Always verify actual testcase classes, not workflow label/latest run.
- Parent downloaded each module's exact instrumentation XML: curriculum/evaluation `48589532523`10/0/0/0; allowance `48587837748`2/0/0/0; surveys `48595834749`4/0/0/0; resignation `48590196873`6/0/0/0. These separate focused suites are not one integrated final artifact.
- First full parity run `48599296417`, source `d42ef1a`: downloaded JVM169/0/0/0, emulator125tests/1failure/0errors/0skipped. Sole failure was the same synthetic-accessor reflection argument-count error, already corrected with typed invocation; no production failure inferred from it. Last monitor fix/full rerun remains pending. Current visibility-persistence test is at a later source and must be included before a final release claim.
- Development version0.5.0/code5 only. No new release/APK publication yet; `v0.4.0-test` remains the last published artifact. All QA fixtures synthetic and no real attendance, survey, resignation or payment submission executed.

## Final review corrections — still not released

- Full parity candidate `24c0dfd`, CI `48600620310`: success; downloaded XML **170JVMtests/0failures/0errors/0skipped**, **125emulator tests/0failures/0errors/0skipped**, lint0errors/148warnings. This APK predates the subsequent independent review fixes and is deliberately not published.
- Independent module review `deleg_404f9416`: survey uncertain guard keyed by generation can be bypassed by reauthentication; typed choices/restored results/session replacement issues. Separate fix worker owns only survey files and tests. No production survey PUT executed.
- Data-boundary review found supplied foreign evaluation/curriculum ownership ignored, own profile numeric IDs rejected, explicit null next_page misread and duplicated pagination counted. Genuine RED `48602420644`, source `4aecb07`:176JVMtests/6expected failures. Minimal fixes `1725e01`; compile attempt `48603528184` failed because Android JSONObject lacks public `valueToString`, not a domain failure. Android-compatible scalar serialization `3eb5068`; downloaded GREEN `48604683335`:**177tests/0failures/0errors/0skipped**.
- Visibility test `48600814560` source `6c36f58`:12native tests/1failure, visible item never became read. Diagnostic `48602716461` source `e55f4fd`:5tests/1same failure with actual `focus=true`, complete labels/body visible. Layout/post could run before focus with no later layout; `8958908` adds focus-gained visibility recheck. Follow-up at `8958908` failed compilation on the already-known JSONObject API; combined Android-compatible source `3eb5068` focused run `48604689690` pending. No visibility assertion weakened.

## Survey review regressions verified

- Separate fix worker changed only survey files/tests at `c8ce827` + `51d4103`: uncertainty persisted by hashed verified account/survey independent of session generation, generation still authorizes dispatch; typed JSON selection restoration; result memory per survey; retained repository/draft/result reset after credential/generation change. No user answers or credentials persisted.
- Parent downloaded `48604901358`, exact source `51d4103`: **11native tests/0failures/0errors/0skipped**, actual SurveyReviewInstrumentationTest classes present. Includes timeout then same-account re-login with in-memory flight cache cleared (persisted guard alone blocks duplicate), different-account isolation, numeric-vs-string radio/dropdown/checkbox after rotation, per-batch completed/uncertain state, retained repository invalidation. Separate JVM run `48604893027`: **177tests/0failures/0errors/0skipped**.
- Parent verified visibility/focus corrections at source `3eb5068`, `48604689690`: **12native tests/0failures/0errors/0skipped**, includes real visible-notice read mark, content-change/account isolation, warnings and navigation. No longer pending.
- Full parity run `48606224940`, exact source `b997c69`: parent downloaded **177JVMtests/0failures/0errors/0skipped**, **133emulator tests/0failures/0errors/0skipped**, lint0errors/149warnings; signature/16KB alignment and remaining full stages succeeded. Additional original Home/Akun criteria and explicit official logout are still being implemented before the final release gate, not silently marked done. This success does not cover later source changes.

## Home and explicit logout — focused evidence only

- Parent downloaded exact `dbe17eb` Home/navigation run `48608773415`: **12native tests/0failures/0errors/0skipped**, actual ParticipantHomeInstrumentationTest and ParticipantNavigationInstrumentationTest. Covers lifecycle/offday/survey CTA, revision/pending summary and account/period-scoped leave-policy dismissal. Source uses avatar initials, not fetched profile photos.
- Parent downloaded exact `19a9821` logout run `48609610935`: **2native tests/0failures/0errors/0skipped**, actual OfficialLogoutInstrumentationTest. Entry/cancel/recreation produce no WebView/session mutation; fixture HTTP503 still clears local vault/generation/schedulers. Repository unit evidence at earlier `d4e79e5`, run `48608756003`: **183JVMtests/0failures/0errors/0skipped**; the owned repository test exercises consent, failure, timeout and replacement generation. These are test transports, not a real server logout.
- Official logout sends captured credentials once, preserves replacement sessions and gates optional SSO navigation on the actual asynchronous cookie/DOM-cleanup acknowledgement for the same generation. No real SSO/logout call executed in QA; JWT revocation is not verified.
- Review `deleg_96b5b1a3` read-only at `b997c69` found the four targeted survey corrections and core numeric-ID/pagination/foreign-owner corrections resolved; no remaining blocker in that bounded review. Process-death coverage resets in-memory flight state and uses persisted preferences; it does **not** kill/restart the Android process.
- Participant-account navigation RED `48611594276`, exact `065e5cf`: downloaded **4native tests/1expected failure**, `accountOffersOfficialLogoutSeparateFromLocalDisconnect` fails `Missing menu Keluar akun resmi`; other navigation tests pass. `31040f6` adds only a native route to the existing confirmation Activity; no logout occurs on account rendering.
- Final logout repository JVM run `48609602314`, exact `19a9821`: parent downloaded **185tests/0failures/0errors/0skipped**, including **3OfficialLogoutRepositoryTest** testcases. Supersedes earlier repository-only evidence above.
- Screenshot run `48611928012`, exact `b97cb2f`: **5tests/5failures**, all `Screenshot missing or empty`; expected native label/no-WebView assertions reached before capture. No screenshots were produced. `b99cc22` replaces the quoted shell chain with separate bounded commands and checks command output; focused screenshot+navigation run `48613091817` pending. No product UI fix inferred from a capture-harness failure.
- Full build `48612511302` at `31040f6` intentionally cancelled after screenshot-harness correction; no acceptance inferred. Replacement full gate `48613163099` at exact `b99cc22` pending. Parent source-safety suite **10passed**, `git diff --check` clean; redacted gitleaks scan `540097f..b99cc22` reports **83commits/no leaks**. Personal/visual content must still be inspected separately.

## Screenshot/navigation GREEN and logout rotation regression

- Parent downloaded `48613091817`, exact `b99cc22`: **9native tests/0failures/0errors/0skipped**, actual ParticipantParityScreenshotTest and ParticipantNavigationInstrumentationTest; **7PNG** screenshots captured in the living emulator. Includes native hub, curriculum/focus, evaluation, allowance/masked account and survey form; no WebView and only explicit synthetic fixtures. Contact sheet inspected: hierarchy/labels readable, account number masked, evaluation content continues below viewport; not live-account evidence or pixel equality.
- Bounded independent Home/logout review `deleg_3cf647b7` found one P2: recreation during POST loses callback/result, permanently hiding the SSO-continuation button. No security blocker or new Home blocker in the scoped review.
- Actual regression RED `48613815001`, exact `8755124`: downloaded **3native tests/1expected failure**, `rotationDuringLogoutRetainsOutcomeAndOffersSsoWithoutRepeatingLocalDisconnect`: `Rotated logout lost its result/SSO continuation`; existing entry/cancel and fixture-failure tests pass. No credentials present in the new test; repository cannot send an external POST. Session lock forces recreation before the operation can finish.
- `65f7266` retains only an operation's volatile outcome/completion across configuration changes, independent of old Activity; no retained credentials/WebView, no second dispatch. Current Activity consumes the outcome then awaits actual cleanup acknowledgement; SSO remains explicit. Focused rotation/navigation and full product gates dispatched at this exact SHA; pending. Process death mid-request still fails closed and does not retry automatically.

## Integrated regression failures and scoped logout GREEN

- Full `48613163099`, exact `b99cc22`: parent downloaded **185JVMtests/0failures/0errors/0skipped**, **146native tests/3failures/0errors/0skipped**. Failures: two MainActivitySmokeTest fixtures still assume pre-parity Home cached data/unknown CTA behavior; one native editor key-injection comparison reads `ifxture` instead of `fixture`. Signature/alignment post-test gate was skipped; no release claim.
- `350332c` changes **tests only**: Home smoke now supplies verified-shaped ParticipantHome plus profile/clock, asserts unknown state is `Coba Lagi`, then still requires the known-day action to launch the native editor. Editor test still injects real keys and asserts exact full text, but drains the UI after each key rather than batching all events; no setText substitution, dropped assertion, or production editor change. Effect remains pending the full rerun `48615963793` at exact `350332c`.
- Parent downloaded focused logout/navigation `48615027140`, exact `65f7266`: **7native tests/0failures/0errors/0skipped**. Includes actual `rotationDuringLogoutRetainsOutcomeAndOffersSsoWithoutRepeatingLocalDisconnect` passing after RED, repeated recreation, no automatic WebView, exactly one local generation change, native logout route and unchanged four-menu hub. No real authenticated POST performed.
- Full gate `48615036862` at `65f7266` predates the test corrections; do not conflate it with final source `350332c`.
- Bounded independent fix review `deleg_72647ba2` accepted the retained-operation correction: no new security/logic finding in scope, worker captures application context/operation only, recreation does not dispatch again, SSO consent and generation/cleanup guards remain. Parent GREEN is the downloaded 7-test report above, not the static review itself.

## Combined source 350332c — one remaining input regression

- Parent downloaded full run `48615963793`, exact `350332c`: **185JVMtests/0failures/0errors/0skipped**, **147native tests/1failure/0errors/0skipped**. Both corrected MainActivitySmokeTest cases pass; scoped logout rotation/navigation also pass. Remaining failure is `officialIsoProfileWithOptionalParticipantStatusAllowsTypingBeforeGps`: key order `fxture`-prefix comparison, actual `fxiture` vs expected `fixture`. No release/signature gate passed in this run.
- Earlier full `48615036862` at `65f7266`: **185JVM/0failures**, **147native/2failures**, both old Home fixtures; editor test happened to pass before its first harness correction. Input behavior is intermittent, not a proven production typing defect or proven fix.
- `04bdfe4` changes only instrumentation input: suppress the concurrent software IME for hardware-key injection, require exact text/caret progress after each injected key with a bounded diagnostic wait. Full text/no-GPS-submit assertions remain; no production field behavior or setText bypass changed. Focused actual emulator run pending; no success inferred.

## Final combined GREEN and published prerelease 0.5

- Parent downloaded `48618377672`, exact `04bdfe4`: **6native tests/0failures/0errors/0skipped**, actual NativeAttendanceInstrumentationTest including complete real-key entry with missing/null optional participant status, exact text/caret assertions and no-GPS send guard. This is hardware-key instrumentation with software IME suppressed, not a full software-keyboard/device matrix.
- Final full run `48618589877`, exact source **`04bdfe44d72c1cee4900c987adadc6d368ef73cc`**, completed/success. Parent downloaded and parsed **185JVMtests/0failures/0errors/0skipped**, **147native tests/0failures/0errors/0skipped**; Python10/Rust8, Rust fmt/clippy, Android ARM64/x86_64 JNI, APK/instrumentation compilation passed. Actual classes include all new participant modules, Home/navigation, logout rotation and previous attendance/history/alarm/session/location regressions. Lint **0error/0fatal/157warnings**. Signature v2 and ZIP16KB alignment passed in the same job.
- Seven feature screenshot PNGs from this exact run were downloaded and visually inspected: fixture labels, native hub/curriculum/focus/evaluation/allowance/survey, masked account number; content below viewport requires scrolling. Synthetic rendering only, not production account success or pixel identity.
- Published public prerelease https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.0-test; tag resolves to the exact full-tested SHA above, not later documentation HEAD. Parent read back prerelease/non-draft state and all **5assets**, then downloaded every asset through unauthenticated HTTPS and confirmed exact bytes/checksums. Previous `v0.4.0-test` and its4assets remain unchanged.
- APK `magang-pengingat-0.5.0-test.apk`: **7621611bytes**; SHA256 `7b243ca54e1b1b069ca0a0b4fd39313e645638701acbd4a13942cac7995d6100`. v2 certificate SHA256 `899afbbd1d7ac6d5609944346a350e43ddad54d2eded5ea53c5caefe14e818b0` differs from0.4. Release prominently warns that uninstall/reinstall loses local session/settings/templates/date consent, not official server data. Production-stable signing is not implemented.
- Redacted history scan `540097f..04bdfe4` plus subsequent documentation through `b6774b6`: **92commits/no leaks**. Public screenshot/fixture content reviewed separately. No real attendance/survey/resignation/logout auth mutation executed during QA.
- Source0.5 is **not full feature parity**: bounded native SurveyJS subset, avatar initials instead of remote photo, polling instead of web push, PDF/device acceptance limits explicitly recorded in release notes and `PARTICIPANT-PARITY-STATUS.md`.

## Account screenshot incident — hotfix in verification

- User screenshot: blank identity labeled `Belum masuk`, encrypted-local-session explanatory text, truncated generic account-load toast. This proves failed profile display, **not** the underlying HTTP response, expired token or production role casing.
- First-party public source `BLKXYcJU.js@3913` and `BOoHkZ2e.js@53262` lowercase `user_type` before participant dispatch. Native ParticipantApi previously required exact lowercase `peserta`; `PESERTA`/`Peserta` fail despite the official client accepting them. Live unauthenticated public config still resolves to the same API base/build snapshot; no user credentials accessed.
- RED `48665622998`, exact `dffba18`: parent parsed **188JVMtests/2failures/0errors/0skipped**, proving role-case rejection and missing safe HTTP diagnostics. RED `48665628331` at the same source: **3native tests/3failures/0errors/0skipped**, missing persistent account-error state. Tests use fixture transports only.
- Hotfix `f8fa058`: accept only case-insensitive participant role and canonicalize it for native consumers; non-participant access remains blocked. Preserve verified identity only for same-session transient failures, clear unauthorized/replacement identity, retain safe inline error with HTTP status instead of truncated generic toast. Load account before optional clock/reminder synchronization. Version0.5.1/code6. No real-account success claimed; focused and full gates pending.

## Account hotfix review corrections — not yet released

- Independent review `deleg_7c69a574` found stale-generation callback can leave loading locked/old identity visible, and message-based classification retains identity on role/validation/auth rejection. Parent reproduced both: `48667994480`, exact `86952cf`, **5native tests/2expected failures/0errors/0skipped**; previous3 tests still pass.
- First candidate `f8fa058`, focused `48666987855`: **16native tests/0failures/0errors/0skipped**, parent XML read; it does not include the later two review regressions. Full `48666994747` failed two old tests which deliberately rejected uppercase `PESERTA`; first-party contract accepts it. The assertions now accept exact case-insensitive participant role while still rejecting mentor/operator/empty/null/`PESERTA_ADMIN`, with positive uppercase coverage. No broad role fallback.
- `788d284` explicitly marks only transport/429/5xx failures retryable; all auth/role/shape/session failures invalidate displayed identity. Session-generation reconciliation clears obsolete loading/profile/Home before a new load and before processing an old callback; old callbacks cannot clear a new request. Optional clock sync cannot erase a verified profile. Source-safety10passed, diff-check clean; focused+full gates pending. No production API mutation/credentials used.

## Account final focused GREEN and review

- Independent bounded follow-up review `deleg_acc614cc` passed: explicit transient classification and session-generation reconciliation resolve both targeted findings; no new security/logic issue in that scoped review. Static review is not runtime proof.
- Parent downloaded focused `48669205652`, exact `788d284`: **18native tests/0failures/0errors/0skipped**, actual AccountFailureInstrumentationTest/Home/Navigation classes. All5 account tests passed, including old-generation loading release/identity clearing and rejected-role invalidation, safe visible errors and same-session transient preservation. Full build `48669212537` pending; no real-account success inferred.

## Account full gate attempt1 — blocked by emulator system ANR

- Full `48669212537` attempt1 at exact `788d284`: parent parsed **188JVMtests/0failures/0errors/0skipped**, **152native tests/4failures/0errors/0skipped**. All account regressions pass. Failures: AutoSubmit template UiAutomator lookup, first injected editor key empty, announcement visibility `focus=false`, guide zoom UiAutomator lookup. Post-test signature/alignment stage skipped; attempt1 is not releasable evidence.
- Parent inspected actual screenshots from this run: `native-home-fixture.png`, `participant-parity-fixture-hub-perkembangan.png`, `native-attendance.png`, `participant-parity-fixture-survei-native.png` are visibly covered by the system dialog **Pixel Launcher isn't responding**, with Close app/Wait actions. This is concrete infrastructure interference, not permission to weaken the focus/read-state/key-input assertions or call the app verified.
- Requested a fresh-runner rerun of the **same exact source and full unchanged test suite**. No application/test change made to conceal these failures. Release remains gated on a clean full attempt and its actual artifacts.

## Account hotfix0.5.1 — full GREEN and public release

- Full `48669212537` **attempt2**, exact source **`788d284197f42b11a42444ad04ccc2671b907274`**, completed/success. Parent downloaded the sole latest artifact `16468955333` (`maganghub-native-33`) created at attempt2 completion, not attempt1's discarded artifact. Parsed **188JVMtests/0failures/0errors/0skipped**, **152native tests/0failures/0errors/0skipped**. Python10/Rust8, fmt/clippy, JNIarm64/x86_64, signaturev2 and ZIP16KBalignment passed. Lint0error/0fatal/157warnings.
- Same source and assertions as attempt1; no retry-based assertion weakening. Attempt2 screenshots of Home/hub/editor/survey inspected, no PixelLauncher ANR overlay. Still fixture evidence, not verified user account behavior.
- APK manifest decoded: package `dev.kalane.maganghub`, versionName0.5.1/versionCode6. DEX contains the new parser/account-error/session-reconciliation code; differs from0.5.0. APK7621611bytes, SHA256 `0857bab84161497e0ecc6990989a022989fdf7113adbe12a669f9d0246341783`.
- Published https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.1-test; parent verified exacttag788d284, prerelease/non-draft, and all4assets by anonymous HTTPS download and byte/checksum comparison. Existing0.5.0 remains intact. v2signer `aca8ad7dabb400a773aa7ef7e6be1a59ffd5e5bb16f212aa35224cb6d85f5791` differs from0.5.0; release prominently warns local-data backup before uninstall/reinstall.
- Actual user's failing HTTP/role remains unavailable; claim is reproduced parser/error/session fixes plus verified build, not guaranteed live-account resolution. Release asks for Akun > Sinkronkan akun, re-login/save only if HTTP401, and screenshot full safe error if unresolved. No credential request or production business mutation.

## Exact attendance dropdown reference —0.5.2 candidate

- Latest user reference supersedes earlier informal wording: exactly **Hadir**, **Tidak Hadir Dengan Keterangan**, **Tidak Hadir Tanpa Keterangan**, in that order. Scope is the form dropdown plus matching review/read-only attendance text; calendar legend/payment taxonomy not changed. User's screenshot does not authorize changing API values or existing server records.
- RED `48688425393`, exact `f8f7797`: parent downloaded **2native tests/2expected failures/0errors/0skipped**, actual AttendanceLabelsInstrumentationTest. Dropdown shows `[Hadir, Izin, Tidak Hadir]` instead of reference; read-only ON_LEAVE still displays Izin. No real login/GPS/POST.
- `c40a0b3` changes only those5 display strings and version0.5.2/code7. PRESENT/ON_LEAVE/ABSENT mapping, validation, submission endpoints/payload and persisted records remain unchanged. Python10passed/diffclean; focused actual-popup/codes/read-only tests and full exact-source gate dispatched, pending. Prior uncommitted test expecting `Izin tanpa keterangan` removed to follow the latest reference.
- Independent read-only review `deleg_9d0d474b` passed: exact three reference labels in dropdown/review/read-only, unchanged API mapping/editor locks/calendar/payment; no security or logic finding in that scoped diff. Runtime acceptance still requires the separate exact-source CI results.

## Attendance label0.5.2 — verified and released

- Focused GREEN `48689306948`, exact `c40a0b3`: parent downloaded **2native tests/0failures/0errors/0skipped**, actual AttendanceLabelsInstrumentationTest. Actual opened-popup screenshot inspected: all3 labels exactly match latest reference, single-line/unclipped. API selection codes, review copy and read-only lock asserted; no GPS/auth/POST.
- Full `48689311723`, exact source **`c40a0b3687e631b59f714d1abb1c8cd4c9709069`**, completed/success. Parent downloaded **188JVMtests/0failures/0errors/0skipped**, **154native tests/0failures/0errors/0skipped**; both new label tests present. Python10/Rust8 plus fmt/clippy, JNIARM64/x86_64, lint0error/0fatal/157warnings, signaturev2 and ZIP16KBalignment passed. Screenshot from this exact full artifact re-inspected, no ANR overlay and labels untruncated.
- APK manifest decoded: versionName0.5.2/versionCode7/package dev.kalane.maganghub; DEX contains both new labels and original PRESENT/ON_LEAVE/ABSENT values. APK7621615bytes, SHA256 `a3f4460444ef8b7396681a064984cf60a7a44f16428816aa24686051b7aca600`.
- Public prerelease https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.2-test exacttagc40a0b3/non-draft verified. All5assets downloaded anonymously and byte/checksummatched, including actual dropdownPNG. 0.5.1 remains available. v2signer `88327b83f5d6c64fe9c3f0a795e0d10f91999f33029a7b0cfe87634a307f7d49` differs from0.5.1; release warns backup local templates/data before uninstall/reinstall. No live-account/API-success claim.

## Explicit leave confirmation —0.5.3 candidate

- Latest request prioritizes explicit consent before either leave option can be sent. Existing generic review dialog is replaced for ON_LEAVE/ABSENT with `Kirim izin ini?`, date/exact attendance label, `Batal` and `Ya, kirim izin`. Choosing a status, cancelling, Back or recreation must never dispatch. PRESENT retains its normal review; all server payload/validation/GPS gates remain unchanged.
- Actual RED `48702690960`, exact `01ccd12`: parent downloaded **3native tests/3expected failures/0errors/0skipped**, missing the specific confirmation. No credentials were installed; even the future positive test reaches only the repository's no-session exit, not a live request.
- `2e674e0` tracks a single reviewDialog, prevents stacked first-tap dialogs, dismisses on destroy, and requires explicit positive action. Outside tapping does not confirm. Version0.5.3/code8; Python10passed/diffclean. Focused actual consent/cancel/Back/recreation/positive-without-credentials tests and full gate dispatched; pending.
- Signing/backup/draft/diagnosis priority pack was only inspected before this user correction; not implemented or silently included in0.5.3.

## Leave consent review and asynchronous test boundary

- Independent bounded review `deleg_6ada6f0a` passed the minimal consent diff: positive-only submission, no stacked dialog, cancellation/Back/outside/recreation do not send, unchanged API mapping. Static review did not execute tests.
- First focused GREEN attempt `48703655589`, exact `2e674e0`: parent downloaded **5native tests/1failure/0errors/0skipped**. Cancellation/Back/recreation and both label tests pass; positive-button test checks submitting in the same callback as performClick, before AlertDialog's queued listener executes.
- `1b05faa` changes only this test: hold the executor with a bounded latch, click the positive button, drain the actual main-thread button event, then assert submitting and disabled send before releasing the repository. No credentials are present; no API dispatch possible. Assertions and production flow retained. Final focused/full exact-source gates dispatched; pending.

## Leave consent focused GREEN

- Parent downloaded `48704451894`, exact `1b05faa`: **5native tests/0failures/0errors/0skipped**, actual LeaveConfirmationInstrumentationTest and AttendanceLabelsInstrumentationTest. Cancel/Back/recreation/status selection never enter submitting, repeat first tap does not stack dialogs, explicit positive enters dispatch with queued executor held; missing credentials prevent all external provider calls. API label mapping and read-only state remain verified.
- Actual screenshot `native-leave-confirmation.png` inspected: title, date, exact attendance label and BATAL/YA,KIRIMIZIN readable/unclipped; no system ANR overlay. Fixture only, not real account or successful API write.
- Final full gate `48704458835` still pending. No0.5.3release yet. Earlier full candidate `48703659344` is not final acceptance.

## Leave confirmation0.5.3 — full GREEN and public release

- Full `48704458835`, exact source **`1b05faaf6bbb42979550c5ff614f034a3bc3cf05`**, completed/success. Parent downloaded **188JVMtests/0failures/0errors/0skipped**, **157native tests/0failures/0errors/0skipped**; all3 LeaveConfirmationInstrumentationTest cases present/pass. Python10/Rust8 plus fmt/clippy, JNIARM64/x86_64, signaturev2/ZIP16KBalignment passed; lint0error/0fatal/157warnings.
- Final full-artifact confirmation screenshot inspected: title/date/exact status/BATAL/YA,KIRIMIZIN readable, no ANR overlay. Manifest decoded0.5.3/code8; DEX contains confirmation copy plus unchanged API enums. Earlier full candidate `48703659344` had188JVMpass and157native/1failure on the already-corrected asynchronous positive-button test, not a releasable build.
- Public prerelease https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.5.3-test; exacttag1b05faa/prerelease/non-draft verified, all5assets downloaded through anonymous HTTPS and byte/checksummatched. Prior0.5.2 remains intact. APK7621615bytes; SHA256 `970f97d14e2b4a4f500a6ca28c3cb077c680ae6421b291a119a3f215d5481adc`.
- v2signer `23fb15a72952e327c9f12fd68d47831ca01d09986f61494024ce3160f01b7491` differs from0.5.2; release warns local-template/data backup before uninstall/reinstall. Stable signing/backup/draft/diagnosis pack is not included. No production business mutation or live-account success claimed.

## Priority0.6 signing — independent review, runtime pending

- `395888c` introduces persistent PKCS12 release signing with fail-closed missing credentials, no debug fallback for release, public certificate pin and a two-phase emulator replacement test. Signing material stays outside source/artifacts; GitHub secret names were read back after provisioning (values never recorded).
- Static RED: `scripts/test_stable_signing.py` initially failed two missing-signing contracts. After implementation all13Python source-safety tests passed; bash syntax and diff checks passed. These are not proof of an installed APK.
- Independent read-only review `deleg_7584ab9a` passed `314005d..395888c`, no security/logic findings. Reviewed debug/release key agreement, non-debuggable release assertion, preferences/session/template decryption after `adb install -r`, runner key cleanup and artifact paths. Reviewer did not run a device or API.
- Parent read full CI `48711321421` at exact `395888cc5a1fd026925abfad060ec1ea0be54e9c`: Kotlin/JVM/lint/APK assembly succeeded; emulator and replacement phases pending at this update. No0.6release or data-retention acceptance claimed.
- Parent diagnostic-only check source contract observed RED then GREEN: the explicit read-only caller can disable auth-refresh POST; ordinary existing callers retain refresh behavior.14Python static tests pass on the current parent working tree. Feature integration/full exact-source gate still required.

## Priority0.6 integration — exact artifacts and review blockers

- Backup `a01635a`: parent downloaded latest native `48713121024` **6tests/0failures/0errors/0skipped**, unit `48713124494` **191/0/0/0**. Earlier codec RED `48709267506` was189unit/1expected failure; strict codec GREEN plus SAF privacy/cancel/fixture round-trip/preview/atomic merge were read from XML. No live provider writes.
- Draft child native `48711173540` failed1of18: positive-dialog test asserted text before Android's posted listener. Parent corrected test timing only. Final child unit `48711328950`188pass; this is not draft native acceptance.
- Diagnostics formatter actual RED `48711040575`190unit/2missing formatter failures, GREEN `48711410195`190unit/0failure. Screen RED `48711415328`1missing Activity failure. Parent integrated Activity/manifest/account route and GET-only refresh option.
- Integration `48713785597`, exact`c190253`, actual17native/2failures/0errors/0skipped: logout erased templates; navigation test clicked nonclickable TextView instead of its native target. All other15cases (draft/backup/diagnostics) passed. `ad851ad` uses clearSchedule() plus draft clear at logout; navigation harness now clicks actual clickable ancestor. Focused logout `48714761913` pending; no GREEN inferred yet.
- Signing full first attempt `48711321421`188unit passed,157native/8failures; parent inspected screenshot showing **Pixel Launcher isn't responding**, stealing focus from unrelated UI tests. Same-source rerun dispatched without weakened assertions. No upgrade-data-preservation result existed on first attempt because it failed before that phase.
- Independent review `deleg_edd8fa5d` found draft stale recovery after newer edits, edits lost during in-flight submission, dirty state cleared before successful persistence; backup import refresh replacing unsaved editor; diagnostics stale verified snapshot after session change. Logout integration gap already covered by actual RED above. These are release blockers, not a completed0.6release; fixes/regression gates pending.

## Priority0.6 review corrections — focused evidence, full gate pending

- Parent read back signing full `48711321421` attempt2 exact`395888c`:188JVM+157native/0failure/0error/0skipped. Actual `upgrade-seed.txt` and `upgrade-verify.txt` both `OK (1 test)`; non-debuggable release replacement preserved template/Keystore, session and preferences without uninstall. v2 signer matched public pin `fa27489e5520f95eb4c5864f0eeb1c5db1c4ea8d9c3b9d05646901615fbe379c`. This spike did not include later priority features or partial-draft retention.
- Logout `48714761913`, exact`ad851ad`: parent XML **5native/0failure/0error/0skipped**; includes template preservation, dated-plan revocation, personal-draft deletion and explicit native diagnostic route. No official logout request was sent by the preservation fixture.
- Draft revision RED `48714839294` exact`96b1b57`:3native/3expected assertion failures. Parent XML GREEN `48715579928` exact`f7a0947`: **11native/0failure/0error/0skipped**. Explicit tests reproduce held-IO stale restore, editor lock/reopen during failed submission and save failure followed by pause retry without a new edit. Matching revision is cleared only after successful commit; no automatic network retry.
- Backup/diagnostics review RED `48714980878` attempt2 exact`18f5ce5`:10native/3expected failures; attempt1 Maven429 was infrastructure failure, not domain RED. `47931d9` preserves editor/selection after import and invalidates stale diagnostic results before publication/copy; focused `48716298990` pending at update.
- Combined exact SHA **`1a92071cf6133b8454e739f183bd2769923162eb`**, immutable QA ref `qa-priority-full-1a92071`, full gate **`48716610885`** dispatched.14Python safety checks/diff/bash syntax passed locally. Full runtime now also checks encrypted partial-draft retention and a post-upgrade native smoke on the actual non-debuggable release. No0.6release yet; focused GREEN does not replace this combined gate or real-device/provider acceptance.

## Diagnostic generation fixture correction

- Focused `48716298990`, exact`47931d9`, completed failure: parent XML10native/1failure/0errors/0skipped. Import editor-preservation and stale-clipboard checks passed; queued-result check tried to assign fixed session101/102 after a previous case had advanced to201/202. AppState intentionally rejects decreasing generations, so this test did not cause the session change it claimed.
- `e4db6dd` changes test setup only: capture current session generation and advance by1. Assertions, queued callback timing and production guards unchanged. Final immutable ref `qa-priority-final-e4db6dd`, exact **`e4db6dda662c1fa9d16a15e1de98f722f4866966`**: focused `48717149703`, full **`48717152884`** pending. Prior full `48716610885` is superseded for acceptance by this exact-source run, not silently called GREEN.

## Independent correction re-review

- Read-only `deleg_d12261d1` passed the six targeted corrections in `c190253..1a92071`: revision guard on restore, submit-time editor lock, matching successful persistence acknowledgement, import editor preservation, diagnostic UI/clipboard generation checks, logout preserving templates while clearing plan/drafts. No security or logic findings; no device/API/build execution by reviewer. Final exact-source emulator and release gates remain required.

## Priority0.6.0 — integrated full GREEN and public release

- Parent downloaded full **`48717152884`**, exact **`e4db6dda662c1fa9d16a15e1de98f722f4866966`**: **193JVM +180native/0failures/0errors/0skipped**. Native includes11draft lifecycle/store/revision,7backup,3diagnostics and2priority account cases alongside existing modules. Focused `48717149703` sameSHA10native/0failure independently parsed.
- Actual `upgrade-seed.txt` and `upgrade-verify.txt` both `OK (1 test)`: same-signer `adb install -r` preserved preferences, session, template and partial draft/Keystore; non-debuggable release asserted. Actual `release-native-smoke.txt`: **OK (20 tests)** on released variant, including local logout/diagnostics/store/backup/leave confirmation. No external business mutations.
-14Python safety checks/Rust tests/fmt/clippy/JNIARM64+x86_64/signaturev2/ZIP16KBalignment passed. Debug and release lint each0error/0fatal/164warnings. Manifest decoded from releaseAPK:dev.kalane.maganghub/0.6.0/code9, non-debuggable, Androidbackup+cleartextdisabled. Secrets history scan26commits passed; no keymaterial found in downloaded artifacts.
- Parent inspected exact-build backup screenshot and leave-confirmation screenshot: actions/readable date/status, no system ANR. Screenshots prove fixture rendering, not real-account/provider acceptance. Earlier full `48716610885` failed and is superseded by corrected test-generation exactsource, never declared GREEN.
- Public prerelease https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.6.0-test verified non-draft/prerelease; tagtarget exacte4db6dd. All5assets anonymously downloaded and compared byte-for-byte+SHA256SUMS. APK6709985bytes/SHA256`2be65a59b14557b89e85d9e0ac94dd11d66b33c793fbd56f3d817fe9caf76fb7`; prior0.5.3 remains available.
- Persistent signer`fa27489e5520f95eb4c5864f0eeb1c5db1c4ea8d9c3b9d05646901615fbe379c` differs from0.5.x; install warning explicitly requires saving localtemplate/text before uninstall. Newbackup is plaintextJSON template-only; noauth/profile/GPS/schedule/approval. SSO/GPSphysical/liveaccount/OEM acceptance remains pending; survey subset/avatar limitations unchanged.

## Pending device/provider evidence

- Pixel-identical browser/native rendering remains unproven and is not claimed; UI follows official reference with Android-specific permission copy/system font/icons.
- Real-account user-driven SSO/local credential consent, process restart and background refresh.
- Real-device battery policy, Doze, reboot, sound/DND/exact permission revoke and date/time transitions.

## Approved anti-slop UI0.6.1: final exact-source gate

- User approved AFTER audit findings1-9. Direction`DESIGN.md`; upstream`miqdadbadjuber/anti-slop` pin`aff9f88931fd0b168d4d350e6a94c17cd9682c7e`. Prior failures, source-specific RED/GREEN and infrastructure interruptions remain in`anti-slop/follow-up-001-2026-12-11.md`.
- Final full **48766085850**, exact **8d335deb44ca0b4850d100e2ef82af0bae14292f**, parent downloaded and parsed **194JVM+189native**,0failure/0error/0skipped. Actual non-debuggable release smoke **OK (21 tests)**. Python15/Rust8/fmt/clippy/ARM64+x86_64JNI/signaturev2/ZIP16KBalignment passed; lintdebug/release169warnings each,0error/fatal.
- Real upgrade now downloads checksum-pinned public0.6.0APK, seeds encrypted template/session/partial draft/preferences, installs0.6.1 via`adb install -r` without uninstall between phases, verifies actual old/new version and decryption. Seed/verify each **OK (1 test)**. Not a claim about cross-signer0.5.x migration or all real devices.
- Complete actual-system matrix **48766081533**, sameSHA:320/360/411/600dp normalfont and320dp/font2.0,5runs each **OK (1 test)**,37nativePNGs. All31calendar date targets at each size, actual report/template softwareIME at360dp and44dp visible typing area. Root IME-padding bug reproduced with12px visible, fixed by parent inset container; real411dp calendar clipping fixed with nativeSpace blank cells. No target/IME assertion weakened.
- Parent decoded finalAPK:dev.kalane.maganghub/0.6.1/code10,non-debuggable,backup/cleartextdisabled,minSdk26/target35; signerSHA256fa27489e5520f95eb4c5864f0eeb1c5db1c4ea8d9c3b9d05646901615fbe379c matches0.6.0. APK6709985bytes,SHA256`1eec2c56ba7d8a2b1d3320bbbc3ebcce3de41a8e22ba65ccea1c5bef4b275156`.
- Independent reviews cover main presentation, lifecycle/focus listener, inset wrapper, calendarSpace and final copy separator with no confirmed security/logic findings. Static review separate from runtime. Parent four-block Delivery Gate and element-action evidence in`anti-slop/delivery-001-2026-12-11.md`; claims scoped to approved corrections and tested fixtures, not full WCAG/TalkBack/liveprovider acceptance.
- Public prerelease https://github.com/Cliffamr/maganghub-companion/releases/tag/v0.6.1-test published. Parent independently read anonymous release/tag APIs: non-draft/prerelease, exacttag8d335de. All6assets anonymously downloaded HTTP200, byte-identical and SHA256SUMS matched: APK, release notes, full parentDeliveryGate, UIevidenceZIP, realfixturepreview, checksum list. 0.6.0 remains public, same target and5assets. No real-device/provider success inferred from publication.

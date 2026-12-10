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

## Pending evidence

- Full Rust test/fmt/clippy output and Android ABI build.
- Full Android compile/unit/lint, instrumented JNI/home/vault/scheduler/notifications tests.
- Actual APK install/launch, signature+16KB alignment verification, screenshot inspection.
- Real-account user-driven SSO/local credential consent, process restart and background refresh.
- Real-device battery policy, Doze, reboot, sound/DND/exact permission revoke and date/time transitions.

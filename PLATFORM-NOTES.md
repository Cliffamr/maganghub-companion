# Android platform layer

- Implemented owned Kotlin layer: `AppState`, encrypted `SessionVault`, read-only `OfficialApi`, WorkManager/alarm scheduling, notifications, bounded alarm service, receiver, consented official WebView login.
- Added pure-policy tests for safe home-field reduction, strict navigation/HTTPS upgrade, credential header-injection rejection, dashboard capture boundary, same-day terminal preservation.
- Security choices: AES-GCM AndroidKeyStore with AAD; no token/cookie logs, Rust forwarding, notification details, or forged `Origin`; token-only capture/refresh until refresh-cookie name is provider-verified; async WebView cookie cleanup is best-effort after local vault/session invalidation.
- Same-day valid complete/off-day cache remains terminal across stale/network failure; prior-day/date-mismatch cache clears. Pending remains freshness-limited. Unknown alarm warning never claims absence.
- Parent integration: `RustCore` remains parent-owned; `MainActivitySmokeTest.kt` reserved; parent must wire UI controls and runtime notification/location permissions. `ReminderReceiver.ACTION_TEST_ALARM` remains available, though direct user-driven service testing is preferred.
- UI observer constant: use public `APP_STATE_PREFERENCES` (`"maganghub_app_state"`), not `"maganghub"`, for `SharedPreferences` change listeners. `SessionVault.hasSession()` is a cheap encrypted-record presence check suitable for UI; background API decrypts and validates credentials.
- Test alarm interface: start `AlarmService` with `ACTION_TEST_ALARM`, extras `test=true`, optional bounded `message`; test path does not write `lastAlarmDate` or status. Login target extra is `LoginActivity.EXTRA_TARGET`; only validated `/dashboard/<segment>` paths are accepted.
- Verification: local Android SDK/JVM/Gradle unavailable by design; no build or dependency download run. Parent CI must run RED/GREEN Android unit/instrumentation/build checks, JNI smoke, and device timing/security matrix.

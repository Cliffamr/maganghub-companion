# Final source review — release blockers

Revision reviewed: `d613ad0` (`main`). Static read-only review of Android source, Rust core boundary, unit/instrumentation tests. No source edits. No tests/build/install/live API executed per request.

## Findings

### P1 — Critical alarm can disappear after authenticated clock sync with unknown attendance

Resolution in `081cc8f`: `OfficialApi.check()` reschedules when reminders are enabled and a valid server clock exists, independently of `handleHome()` success. Source change verified; dedicated API-failure runtime coverage not yet established.

- **Files/lines:** `app/src/main/java/dev/kalane/maganghub/OfficialApi.kt:47-55`; `app/src/main/java/dev/kalane/maganghub/ReminderWorker.kt:15-28`; `app/src/main/java/dev/kalane/maganghub/ReminderScheduler.kt:79-85`.
- **Repro:** Enable reminders without a valid clock cache; `reschedule()` cancels the daily alarm because `/system/time` is unavailable. Run a worker where authenticated `/system/time` returns valid data but `/users/me/home` is malformed, non-200, or otherwise untrusted. `OfficialApi.check()` stores the clock, then `handleHome()` returns `false`; `reschedule()` runs only when `success` is true. The worker ends in `unknown` and never schedules the 23:29 safety alarm. The same gap occurs whenever a valid clock is newly acquired while home status cannot be interpreted.
- **Impact:** Unknown status loses the required critical safety warning. This can occur without asserting absence, but fails the required alarm behavior.
- **Minimal remedy:** Schedule the daily alarm immediately after accepting a valid authenticated `/system/time` sample, independently of home payload success; retain the existing no-clock cancellation. Alternatively, have the worker reschedule after a valid clock sync even when `check()` returns `false`.

## Checked areas with no additional release blocker found

- Server-clock derivation uses authenticated `/system/time`, `elapsedRealtime`, boot count, session generation, and a 24-hour bound; no phone clock/manual zone enters deadline calculation.
- Unknown/malformed/stale/future home data does not produce `pending`, `remind`, `alarm`, or `cancel_today` in Rust.
- Same-day terminal attendance/off-day preservation and prior-day suppression boundaries are enforced.
- Alarm dispatch date/minute/dismiss/snooze guards prevent prior-day and duplicate normal alarms; service audio is bounded to 60 seconds.
- Session vault uses AndroidKeyStore AES/GCM, excludes credentials from backup/plaintext preferences, and logout generation checks prevent stale API commits.
- WebView navigation, SSL, credential capture, geolocation, and API requests show no concrete credential leak or business-mutation path in reviewed source. Current capture stores an empty refresh cookie; token expiry therefore follows the login-again path.

## Verification boundary

No runtime, CI, APK, emulator, build, test, or live-account/API result is claimed here. Existing untracked `AlarmRuntimeInstrumentationTest.kt` was reviewed as source only.

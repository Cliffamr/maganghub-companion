# Security / architecture review

**Scope:** `CONTRACT.md` only. No partial implementation inspected, changed, or treated as evidence. Review date: 2026-12-10.

**Verdict: RELEASE BLOCKED.** The contract is a viable direction for a native Kotlin UI plus deterministic Rust evaluator, but official session delegation, credential handoff, and Android timing behavior remain unproven. The APK must not claim reliable background attendance state until the gates below pass on real devices with an account owner.

## Evidence boundary

The related audit is useful evidence, not an integration contract:

- `LAPORAN-API.md`: one prior authenticated `GET /users/me/home` returned HTTP 200 with only `date`, `has_attendance`, `is_scheduled_off_day`, and `is_holiday`; the session was cleared afterward. Eight unauthenticated read probes returned HTTP 401 with `X-Authentication-Required: true`.
- `INTEGRASI-SSO.md`: the observed flow redirects to `https://account.kemnaker.go.id/auth`; the observed callback is `https://monev.maganghub.kemnaker.go.id/sso/callback`; the official client uses `/auth/login/callback` and `POST /auth/refresh`. Browser/WebView/system-browser/worker cookie sharing was not proven.
- `sso-integration-metadata.json`: custom callback support is `not_verified`.
- `validation-summary.json`: the audit passed provenance/consistency checks, not authenticated endpoint compatibility or provider authorization.

Audit source: `/root/.local/share/maganghub-api-audit/19f96894790078df7b8415efba6d67f22da17a6d-production`.

## Blocking findings

### P0 — Official SSO/session capture is not an approved or proven integration

The official callback and client ID are not evidence that an unofficial Android client may use them. The audit explicitly says custom callback support is unverified and warns against replacing the callback or spoofing `Origin`. Capturing `monev_access_token` from `sessionStorage` and copying a cookie into a native worker is a private credential handoff, not ordinary SSO.

Release requires one of:

1. documented provider approval/registration for this client and its scopes/callback/session use; or
2. a deliberately limited manual-login mode that makes no background API claim and keeps status checks in the official site.

Do not ship a production promise of “official SSO” based only on a WebView reaching the official callback. The real account/device test must prove the exact current flow, token key, cookie attributes, expiry, refresh, revocation, and allowed background read. No credential submission automation, callback substitution, forged `Origin`, provider bypass, or attendance mutation is acceptable.

### P0 — WebView consent and origin boundary need an explicit security protocol

The proposed `evaluateJavascript` capture can be safe only if all of these are enforced:

- capture occurs only after a visible user action with consent text naming the exact stored materials, local-only storage, background-read purpose, retention, and disconnect behavior;
- the top-level URL is parsed and matched by exact scheme/host/port against the small allowlist, immediately before capture; no suffix match, arbitrary redirect, `javascript:`, `file:`, `content:`, or unknown intent scheme;
- the page is the expected authenticated dashboard, not merely an allowlisted host; an allowlisted API host must not become a general script target;
- only the bounded, expected session-storage key and the minimum required cookie(s) for the exact API host are copied; never persist a whole `Cookie` header or all WebView cookies as an undocumented “snapshot”;
- the token is treated as opaque, bounded, never logged, never placed in an Intent, notification, Rust input, crash message, clipboard, analytics event, or URL;
- no `addJavascriptInterface`, `postMessage`, or native bridge is exposed to the page; JavaScript is enabled only because the official site requires it;
- cleartext is disabled, mixed content is `MIXED_CONTENT_NEVER_ALLOW`, Safe Browsing is enabled, SSL errors are cancelled, file/content access is disabled, and external `tel:`/`mailto:` actions require an explicit user action;
- WebView data, cookies, storage, history, cache, and form/autofill material are cleared on disconnect, with completion handled before reporting the session disconnected. “Clear” must not race an in-flight worker.

Android guidance: `https://developer.android.com/privacy-and-security/risks/cross-app-scripting`, `https://developer.android.com/privacy-and-security/risks/insecure-webview-native-bridges`, `https://developer.android.com/reference/android/webkit/CookieManager`.

`getCookie()`/`flush()` and native HTTP cookie use must be proven on the target WebView version. WebView cookies and `sessionStorage` do not automatically become available to WorkManager. A successful foreground login is not proof that a killed-process worker can authenticate.

### P0 — “Every 30 minutes” and “23:29 critical” are not equivalent Android guarantees

`PeriodicWorkRequest` is inexact, has a 15-minute minimum, is delayed by Doze and constraints, and may run late or wait for network. A 30-minute period therefore means best-effort checks, not delivery every 30 minutes. The UI and privacy copy must say this.

The 23:29 path is the only candidate for precise local delivery. On API 31+ exact alarms require `SCHEDULE_EXACT_ALARM` special access unless the app legitimately qualifies for `USE_EXACT_ALARM`; the latter is intended for core alarm-clock/calendar use and must not be selected merely to avoid the user grant. If permission is absent or revoked, an inexact fallback cannot promise 23:29. `canScheduleExactAlarms()` must be checked immediately before scheduling and on the permission-state broadcast.

Use a placement-zone `setExactAndAllowWhileIdle`/equivalent only after the exact-alarm decision is explicit. Do not request battery-optimization exemption as a substitute. The scheduled trigger must be date-scoped and replaced after clock/time-zone changes, reboot, package replacement, and next-day rollover.

References: `https://developer.android.com/reference/androidx/work/PeriodicWorkRequest`, `https://developer.android.com/develop/background-work/services/alarms`, `https://developer.android.com/about/versions/14/changes/schedule-exact-alarms`, `https://developer.android.com/training/monitoring-device-state/doze-standby`.

### P0 — Unknown/offline alarm semantics conflict unless separated from “pending”

The Rust contract says `alarm=true` only for a fresh valid pending response. The receiver requirement also says the 23:29 warning should still sound when offline/unknown, while explicitly not claiming absence. These are different states and must not be collapsed.

Decisive behavior: schedule a user-enabled local safety trigger; at dispatch, suppress it only for a **fresh, date-matching `complete` or `off_day`** result. For stale, offline, auth-failed, malformed, future-dated, or missing data, play/show a generic “status tidak dapat diverifikasi” warning—not “belum hadir”, “absent”, or `pending`. Keep this branch distinct from the Rust `alarm` boolean, or change the contract and tests to define it precisely.

Snooze/stop must stop or defer the current warning only; neither may write attendance, `complete`, `cancel_today`, or a fake successful check. Decide and document whether snooze can suppress the 23:29 safety warning; the current contract says alarm is false while snoozed.

### P0 — Status trust rules need executable, fail-closed invariants

A reminder is allowed only when all are true:

- HTTP status is exactly 200;
- response is an object with exact-type booleans for all four required fields;
- `data.date` is a valid strict `YYYY-MM-DD` calendar date and equals `today` in the placement `ZoneId`;
- `checked_at_ms <= now_ms`, both are nonnegative and within representable bounds, and age is `<=45` minutes;
- no clock/time correction or session transition invalidated the sample;
- `has_attendance=false`, both off-day flags are false, enabled is true, and the current minute is in the configured non-overnight window.

Anything else is `unknown`, with no normal reminder and no absent claim. Test the exact 45-minute boundary, future timestamps, previous/future dates, malformed dates, wrong JSON types, non-200 responses, overflow/large input, and invalid zone IDs. Do not use truthiness or partial JSON parsing.

A cached `complete`/off-day result from yesterday must not suppress today. `lastHomeJson` must be a canonical four-field safe object, not the raw server body. Never infer a placement timezone from province without a verified source; device timezone and server time can differ. `TIME_SET`/timezone changes must invalidate or re-evaluate affected cached status.

Logout/account change must clear status and increment `sessionVersion`. Every worker result must carry the version it read and be discarded if it no longer matches. Cancellation alone is insufficient for an already-running blocking request.

## Credential and sensitive-data controls

`SessionVault` using an Android Keystore AES-GCM key is appropriate only with the following release conditions:

- unique random IV per record, authenticated associated data binding ciphertext to its record/version, bounded token/cookie sizes, and fail-closed decrypt/parse errors;
- no token/cookie in logs, test fixtures, source, Rust input, WorkManager `Data`, notification extras, intents, backups, screenshots, or analytics;
- vault files/preferences and WebView storage are excluded from both Android cloud backup and device-to-device transfer, or the design proves an equivalent safe policy; Android Auto Backup includes shared preferences/internal files by default;
- disconnect deletes vault material and WebView cookies/storage, invalidates worker generations, cancels work/alarms, and does not claim completion until asynchronous cookie deletion has completed;
- refresh is single-flight, bounded by connect/read/call timeouts, retries at most once on the exact official expiry signal, and never treats an arbitrary 401 as proof that every local session should be deleted;
- access token, refresh cookie, and any cookie attributes are never persisted more broadly than necessary. The provider’s actual refresh-cookie lifetime and revocation behavior remain unverified.

Lock-screen notifications can disclose sensitive attendance state. Use generic text or an explicit user-controlled visibility preference; never place raw API data, identifiers, token material, or a detailed absence claim in notification text. Do not collect telemetry by default.

## Android 26–35 platform hazards

- **API 26+:** do not run a persistent background service for polling. WorkManager/JobScheduler-compatible work is the correct baseline. A foreground service must post its notification promptly after `startForegroundService`; it is not a scheduler.
- **API 31+:** background FGS starts can throw `ForegroundServiceStartNotAllowedException`. Prove the exact-alarm dispatch path on every target; do not assume a receiver may start `AlarmService` merely because it is in the background.
- **API 33+:** `POST_NOTIFICATIONS` is runtime permission. Denial means normal and FGS notifications may not appear in the notification drawer; alarm behavior must degrade honestly. Notification channels can also be muted by the user.
- **API 34+:** every FGS needs a declared type and matching permission. `mediaPlayback` is documented for continuing audio/video playback, not a generic escape hatch for background work. Using it for a 60-second local alarm needs a policy/behavior decision; otherwise prefer an alarm notification channel or another platform-supported path. Missing declarations can throw `SecurityException`/`MissingForegroundServiceTypeException`.
- **API 35:** a `BOOT_COMPLETED` receiver cannot launch a `mediaPlayback` FGS. Boot/time/package receivers must only reschedule state and never start alarm audio. Alarm dispatch must stop the service within the bounded maximum and never become a polling loop.
- **All versions:** Doze defers network, WorkManager, jobs, and standard alarms. Only the precise/idle-safe alarm path can start the local warning without waiting for network. DND, battery saver, force-stop, OEM battery management, muted channels, and offline state prevent delivery guarantees. No full-screen or DND bypass is required or justified.
- Notification actions should use direct immutable `PendingIntent`s to the intended Activity/receiver; do not use a notification trampoline. `STOP_ALARM` must not disable the schedule or mark attendance.

References: `https://developer.android.com/develop/background-work/services/fgs/service-types`, `https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start`, `https://developer.android.com/about/versions/15/behavior-changes-15`, `https://developer.android.com/about/versions/13/changes/notification-permission`, `https://developer.android.com/about/versions/12/behavior-changes-12`, `https://developer.android.com/about/versions/oreo/background`.

## Native UI / Rust boundary

The contract requires Kotlin native Activity/views, not React, Tauri, or a web UI. Rust should remain a small deterministic evaluator behind the specified JNI function: no network, cookies, WebView access, UI, filesystem credentials, or logging. `OfficialApi` must reduce the response to the four whitelisted fields before constructing `home_json`; do not forward a raw API response containing incidental PII.

The release artifact must contain tested `arm64-v8a` and `x86_64` JNI libraries and fail safely when input is invalid or the library is unavailable. Actual JNI loading is required; a Rust CLI test alone does not prove Android ABI/linkage. Keep policy decisions (consent, vault lifecycle, scheduling, permissions, notification privacy) in Kotlin/platform code, not hidden in Rust.

## Minimum decisive pre-APK tests

1. **Real-account SSO test, manual and consented:** on a clean API 35 device, complete the official login without the app seeing username/password; verify official callback/origin, explicit capture consent, exact token/cookie scope, encrypted persistence, no log/Intent/backup exposure, process death, WebView recreation, and native worker read. Repeat after access expiry; verify one bounded refresh and one retry. Verify logout during an in-flight check cannot restore the session or status.
2. **Provider/contract gate:** obtain written permission or a documented supported-client path for the callback/session handoff and background read. Without it, release only a no-background-check build.
3. **Rust fixture matrix:** current/previous/future/malformed dates; exact JSON types; HTTP 200/non-200; age `0`, `45m`, `>45m`, future check; complete/off-day/pending/unknown; window boundaries; minutes `1409..1438`; `23:59`; snooze; invalid zone; clock rollback. Assert no false `pending`/absence and no panic.
4. **API 26/31/33/34/35 emulator/device matrix:** notification grant/deny; exact-alarm grant/deny/revoke; inexact fallback; WorkManager uniqueness; reboot; app update; force-stop; `TIME_SET`; timezone change; Doze; battery saver; offline; network restoration; muted channel; direct notification actions; no FGS launch from boot.
5. **Timing test:** use a placement zone different from device zone; test local 23:28/23:29/23:30, midnight rollover, DST-capable fixture zone, and a changed device clock. Inspect `dumpsys alarm`, WorkManager state, notification delivery time, and service stop time. Never call a fallback delivery “exact”.
6. **Critical unknown test:** at the trigger with offline, expired auth, stale cache, wrong-date response, and malformed response, verify a bounded generic verification warning only; fresh `complete` and off-day must suppress it; no network wait may delay local audio.
7. **Data/manifest test:** backup and restore/cloud or device transfer contain no vault/WebView credentials; logcat and crash output contain none; raw home JSON is absent from preferences; exported components, cleartext traffic, WebView allowlist, Safe Browsing, mixed content, immutable PendingIntents, and release WebView debugging pass static inspection.
8. **Manual mutation safety test:** confirm the app never submits attendance, location, reports, refresh mutations beyond the approved auth refresh, or any other business write. Use network assertions plus server-side account history where available.

Until tests 1–2 and the platform matrix pass, document the APK as an unofficial, best-effort reminder with status `unknown` whenever the session, date, network, or freshness cannot be proved. Do not label the user absent.

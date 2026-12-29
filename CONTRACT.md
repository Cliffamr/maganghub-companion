# MagangHub Companion — implementation contract

User asked for a native Android app with Rust core, official SIAPKerja SSO/MagangHub API, reminders every 30 minutes when not yet attended and a critical alarm 30 minutes before 23:59. Latest correction: 23:59/23:29 and date use authenticated account's `/system/time` datetime+timezone, never device wall clock or manually selected placement zone. Server epoch is advanced with Android elapsedRealtime, bound to session generation+boot count and 24-hour maximum sync age; unavailable clock disables deadline scheduling with an explicit warning. AlarmManager uses elapsed-realtime delay, not RTC derived from phone clock. Stop daily reminders/alarm after confirmed attendance or official holiday/off-day; unknown auth/network/stale state must not be labelled absent. No automatic attendance, no location spoofing, no server password/session storage. App unofficial, label explicit. Source approved for private GitHub repo Cliffamr/maganghub-companion + Actions build.

## Placement timezone correction

Latest user correction: WIB/WITA/WIT follows internship placement fields in own official profile. Keep server instant from `/system/time`, convert it to the verified placement zone before date,23.00,23.29,23.59 calculations. No phone timezone, GPS-based zone, domicile or manual override. Unknown/conflicting placement fails closed. Changed zone cancels dated scheduled consent. This supersedes historical provider-timezone-only notes below.

## Scheduled report addition

User explicitly selected saved user-authored templates for auto-send if no attendance exists. Since 0.24.0 saving a schedule for a later date is the approval for that date; only a schedule for the running day asks for a separate confirmation. `docs/AUTO-SUBMIT.md` and `docs/AUTO-SUBMIT-INTERFACES.md` supersede historical no-auto rules only for that dated, explicitly armed report. No fake activity/location, no recurring unconfirmed claims, no live mutation during QA. Manual flow unchanged.

## Latest native revision

`docs/NATIVE-REVISION-CONTRACT.md` and `UI-ACCEPTANCE.md` supersede historical UI/read-only attendance notes below. Native form/history use official API after explicit confirmation; only SSO remains WebView. Visual reference is the original official dashboard, no linen/cacao redesign. Logo provenance in `docs/LOGO-SOURCE.md`.

## Ownership

- Rust agent owns `rust-core/**` only.
- Android platform agent owns `app/src/main/java/dev/kalane/maganghub/{AppState,SessionVault,OfficialApi,ReminderScheduler,ReminderWorker,ReminderReceiver,AlarmService,Notifications,LoginActivity}.kt`, `app/src/test/**`, `app/src/androidTest/**` only.
- Parent owns MainActivity.kt, resources, AndroidManifest.xml, Gradle/CI, docs/release, integration fixes after children finish. Do not touch another writer's files.

## Build

Android package `dev.kalane.maganghub`. Kotlin native Activity/views (not React/Tauri web UI). minSdk 26, compileSdk/targetSdk 35. Kotlin 2.1.20, AGP 8.9.2, Gradle 8.11.1, JDK17, Android NDK 27.2.12479018. AndroidX WorkManager 2.10.1, core-ktx 1.15.0. No Compose/AppCompat overhead. app/src/main/jniLibs/<abi>/libmaganghub_core.so built from Rust target arm64-v8a and x86_64. GitHub Actions emulator API35 x86_64 for native smoke tests. No current local Android SDK/emulator. TDD RED then GREEN evidence required.

## JNI contract

Kotlin `object RustCore { init { System.loadLibrary("maganghub_core") }; external fun evaluate(input: String): String }` in `dev.kalane.maganghub`.
JNI export `Java_dev_kalane_maganghub_RustCore_evaluate`.
JSON input keys:
- `today`: strict YYYY-MM-DD local date in placement zone.
- `minute_of_day`: integer 0..1439.
- `now_ms`: nonnegative epoch ms.
- `checked_at_ms`: last successful/failing attempt ms.
- `http_status`: integer, 200 only candidate valid attendance.
- `home_json`: string containing real API JSON object with data.date, data.has_attendance, data.is_scheduled_off_day, data.is_holiday (all mandatory correct types). No user data forwarded elsewhere.
- `enabled`: bool; `alarm_enabled`: bool.
- `start_minute`: 0..1439 default 480 (08:00).
- `end_minute`: 0..1439 default 1439 (23:59), no overnight range.
- `snooze_until_ms`: nonnegative epoch ms, 0 none.
Output JSON:
- `status`: `pending` | `complete` | `off_day` | `unknown`.
- `reason`: machine text (schema/date/auth/network/stale/confirmed).
- `remind`: boolean true only enabled+pending+within window+not snoozed and fresh (maximum age 45min).
- `alarm`: boolean true only enabled+alarm_enabled+pending+minute 1409..1438+not snoozed and fresh. Deadline 23:59 no new overdue attendance alarm.
- `cancel_today`: true only current valid complete/off_day; can stop today's notifications/alarm, but periodic worker must remain to reset next day. A successful same-day complete/off_day is terminal for reminder purposes even after45min or a later network failure. The45min freshness limit applies to pending claims; terminal sample must still match date and have nonfuture checked_at. Preserve last successful terminal snapshot until logout/account switch/date changes. Unknown critical safety warning is a distinct Kotlin dispatch path, never Rust `alarm=true`/pending.
- `alarm_minute`: 1409.
- `interval_minutes`: 30.
Invalid trust input returns unknown with no remind/alarm, never panic; Rust CLI stdin/stdout for tests must contain no credentials.

## Android state/public API

`AppState(context)` backed by private SharedPreferences for preferences/status ONLY, no tokens. Public mutable properties:
`enabled:Boolean` default false; `alarmEnabled:Boolean` default true; `startMinute:Int` default 480; `endMinute:Int` default 1439; `zoneId:String` default Asia/Jakarta; `snoozeUntil:Long`; `lastHomeJson:String` default "" (store only four whitelisted safe fields); `lastHttpStatus:Int` default0; `lastCheckedAt:Long` default0; `lastMessage:String` default "Belum diperiksa"; `dismissedDate:String` default"" (alarm dismiss only, never fake attendance); `lastAlarmDate:String` default""; `sessionVersion:Long` monotonic for logout race.
`fun evaluate(now:Long=System.currentTimeMillis()): org.json.JSONObject` passes normalized data to RustCore. `fun today(now:Long=...):String`; `fun clearStatus()`; `fun snooze(minutes:Int=10)`; `fun cancelSnooze()`.

`SessionVault(context)` stores AES/GCM encrypted `accessToken`, `refreshCookie` in private file/preferences backed AndroidKeyStore, no logs, no backup, constructor props nullable. Methods `hasSession():Boolean`, `save(token:String,cookie:String)`, `clear()`. Null/malformed/decryption failure -> disconnected; bounded input; logout data cannot resurrect via racing worker. No credentials bundled.

`OfficialApi(context)`:
`fun check():Boolean` blocking call, invoke off UI; updates AppState safe fields/status/message and lastCheckedAt, returns true only actual read success. Reads exact https://monev-api.maganghub.kemnaker.go.id/api/v1/users/me/home, optional /users/me for placement province zone inference and /system/time if useful. No supplied participant ID. Bearer+legitimate local cookie, HTTPS only, no forged Origin or permissive TLS. Single-flight refresh POST /auth/refresh on expiry/401 X-Authentication-Required:true, retry once. Never logout other official sessions automatically, no business mutation. `fun disconnect()` local vault clear + WebView cookies/session cleanup and status, cancels schedule/notifications.

`ReminderScheduler(context)`:
`fun reschedule()` unique PeriodicWorkRequest 30 minutes if enabled, network constrained + next local one-shot exact alarm at 23:29. Fallback inexact when exact alarm permission missing, state UI must explain, no crash.
`fun cancel()` cancels work+alarms+notifications, stops alarm service.
`fun checkNow()` queues one-time worker, no immediate main-thread network.
`fun scheduleSnooze()` one-shot snooze at chosen elapsed duration; dismiss doesn't mark attendance.
`fun exactAlarmAllowed():Boolean`.
BOOT_COMPLETED/TIMEZONE_CHANGED/TIME_SET/MY_PACKAGE_REPLACED/exact permission change receiver reschedule only if user enabled. Always next-day reset preserved after complete.

`Notifications(context)`
channels reminder (normal), alarm (alarm audio attrs/high priority, foreground service), status (low or normal login warning throttled). Explicit immutable PendingIntents, open MainActivity or official LoginActivity; snooze/stop actions explicit receiver. No full-screen intent requirement; no bypass DND; no exact schedule promises.
`fun showReminder()`; `fun showStatus(message:String)` throttled; `fun cancelAll()`.

`ReminderWorker`: reads status fresh if connected; evaluate; pending sends; complete/offday cancels today's visible notifications and any current alarm; next day scheduled remains. Unknown sends bounded reconnect warning rather than absence.
`ReminderReceiver`: explicit actions `dev.kalane.maganghub.ALARM`, `.SNOOZE`, `.STOP_ALARM`, `.SNOOZE_FIRE`; handles boot/time. Check cached date/freshness: no false claims. Critical alarm at 23:29 should still deliver safety warning if offline/unknown (message must say cannot verify, not absent); user enable opt-in. Don't wait indefinitely on network to start alarm; use bounded background recheck, known completion suppress. `AlarmService` plays local system alarm sound/vibrate with bounded auto stop (max60s), foregroundServiceType mediaPlayback, actions stop/snooze/open, no looping unbounded. Recheck status and stop when complete if possible; no long-term foreground polling.

`LoginActivity`: official WebView for actual official site only https://monev.maganghub.kemnaker.go.id and https://account.kemnaker.go.id, https://monev-api.maganghub.kemnaker.go.id navigation allowlist, tel/mail external only if explicit; block arbitrary navigation, mixed content/file/content access, SSL errors, geolocation unless explicitly user grants on real official attendance. No addJavascriptInterface. After official dashboard callback, explicit local session consent, evaluateJavascript only on current official first-party origin to read sessionStorage key `monev_access_token`, validate bounded token then save encrypted local cookie snapshot for official API. No username/password interception, no state/callback replacement, no Origin spoof. Login real user runtime must remain not verified until user/device proves. Official website may need geolocation for manual attendance: permission requested only explicit user website request, bridge to Android coarse/fine, deny outside official origin. No automatic submit scripts.

## Tests

Core tests exact dates, types, stale/future, completion/offday/pending/unknown, windows, 23:29, deadline, snooze. Android unit tests state/allowlist/scheduler parser where feasible; instrumentation must load actual Rust JNI, vault encryption+clear, pending intents/alarm permissions fallback, activity launch; fixtures only isolated test data, never demo user data in release. CI emulator smoke may use settings/status only, never programmatic credential login.

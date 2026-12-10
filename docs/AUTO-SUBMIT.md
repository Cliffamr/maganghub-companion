# Scheduled attendance — approved feature scope

User requested auto-send23.00 when no attendance exists, using their saved activities/messages. Clarification chosen: saved templates selected/confirmed for work actually done, plus custom activity list filling report drafts. This supersedes earlier no-auto-submit design only for a user-armed dated report; no general recurring attendance without daily confirmation.

## Acceptance

- Native screen saves user-authored named templates of activity, lesson, obstacles (each100..5000 trimmed UTF16 chars). No generated/fake activity, location, seeded template or credential.
- Each day user chooses/edits real template and explicitly authorizes a dated PRESENT report for23.00 authenticated server time. Show complete report/date/status in confirmation. No recurring consent across dates or accounts.
- Schedule bound own /users/me.id + session generation; record encrypted at rest with templates, excluded backups. Show armed/attempted/result/cancel. Logout clears scheduled report and templates locally, cancels work/alarm. Expiry/account/date/reboot/untrusted clock are failclosed; no phone clock fallback.
- AlarmManager elapsed delay to23.00 + unique WorkManager fallback. Never claim exact/guaranteed23.00. Fresh authenticated clock and home must be checked at dispatch. Only23.00..23.09 same server date is allowed; delay later requires manual action. Reboot invalidates monotonic clock; resync via app before rearming, don't guess.
- Already has attendance, any existing attendance/log (including draft/revision), holiday/offday/survey/inactive/unknown => no automatic mutation. Scheduled mode only new PRESENT; manual attendance remains separate.
- Background GPS explicit permission education: foreground fine+coarse then separate all-time background settings/API29 permission. Not needed for manual form. At dispatch obtain real nonmock GPS with monotonic age<=60s, reject unavailable/no permission; no cached old/fake coords. No permission bypass/continuous tracking/FGS tricks.
- One persistent claim before attempt protects process death/reboot duplicate. Process-wide repository write guard protects manual/auto concurrency; recheck no existing records immediately before POST. Never auto retry uncertain mutation. Readback exact own content/state before success. Claimed process death stays uncertain until user checks history; never reset armed blindly.
- Cancel and logout race revalidated before irreversible dispatch. Cancellation cannot undo a request already sent; disclose this. Background errors generic notification with no report text, old reminder/alarm23.29 retained.
- Manual form can load template. Auto settings accessible from home/reminders/account, without changing reference styling.
- QA fake transport/test fixtures only; no live attendance mutations. Actual JVM, lint, emulator screenshot/build/signature required; live SSO/GPS/provider behavior remains device acceptance.

## Minimal architecture

Pure AutoSubmitPolicy/models; encrypted AutoSubmitStore; AutoSubmitScheduler+Receiver+Worker single file; AutoSubmitActivity; reuse AttendanceRepository with scheduled-only pre-dispatch guard. Existing AndroidX WorkManager, AndroidKeyStore/LocationManager/AlarmManager stdlib only. All production files parent-owned. Reviewer read-only. No localSDK/JVM install, keep1GiB disk reserve, GitHub Actions tests/build only.

# Scheduled attendance — approved feature scope

User requested auto-send23.00 when no attendance exists, using their saved activities/messages. Clarification chosen: saved templates selected/confirmed for work actually done, plus custom activity list filling report drafts. This supersedes earlier no-auto-submit design only for a user-armed dated report; no general recurring attendance without daily confirmation.

## Send time (0.8.1)

User request: choose when the automatic send happens. The send time is one default setting (Jam kirim, 00.00 to 23.50, default 23.00) kept in plain preferences. Each armed dated report snapshots the minute it was approved with (`sendMinute`, stored encrypted; records without it are 23.00). The review dialog and consent sentence show that exact time and zone. The dispatch window is that minute through minute+9 on the same server date in the placement zone; the 23.50 cap keeps it before 23.59. Changing the setting never alters an already armed report. Everything else stays: per-date approval, trusted server clock, real GPS, no retry of uncertain sends, server decides whether attendance is open.

## Approval when a schedule is saved (0.24.0)

User decision: adding a schedule means it may be sent on that date, except for the day that is already running. This replaces "confirm on the day" for later dates.

- `DatedReport.approvedBy` holds the UUID of the signed-in account and is the single source of truth. The screen states the consent above the save button. The send time is fixed (`sendMinute`) together with the approval.
- `saveDated()` accepts an approval only for the signed-in account and a later server date. A schedule for today still goes through the review dialog and `arm()`.
- Reports saved before 0.24.0 carry no approval and keep asking on their day. An approval of another account is ignored when read.
- On its own date the approved report is set to send without another question: by `DatedReportReminder.schedule()`, a wake-up alarm 60 minutes before the send time, the 30-minute worker and the boot receiver. The dispatch checks are the same as before (session, server clock, placement zone, no existing record, working day, real GPS, one attempt, 10-minute window).
- One attempt uses the approval up, whatever its result. Cancelling, logging out or deleting the schedule withdraws it. A technical stop (clock or zone changed) keeps it, so the report is set again once the server clock is trusted.
- One notification per date: "perlu disetujui" for an unapproved report of today, or a notice that the approved report will be sent, with the time.

## Screen (0.23.0)

`AutoSubmitActivity` has a list page (Jadwal kirim, Template saya) and an editor page. Every approval goes through a dated report for today; the screen no longer arms a template directly, though `arm()` still accepts one and an existing approval of that kind stays listed and can be cancelled. The editor shows only the actions that apply: approve today, save for a later date, cancel once approved, delete once past.

## Reports prepared for one date (0.21.0)

User request: choose a specific date and write a report for that day only, without a named template. Chosen flow then: write in advance, confirm on the day. Since 0.24.0 saving for a later date is the approval; see above.

- A `DatedReport` (id, date, three fields) is encrypted text in `AutoSubmitStore`, at most one per date, 31 in total, today through 60 days ahead by the server date. It is not exported with templates, and survives logout as templates do.
- `arm()` runs only on the report's own server date, after the review for today's report or from the stored approval. `arm()` refuses another date or text that differs from the saved report. An approved report cannot be edited until its schedule is cancelled; deleting it cancels the schedule. A confirmed send removes the prepared copy.
- A dated report may carry its own `sendMinute` (0.22.0); without one it follows the default Jam kirim. `arm()` refuses any other time for a report that has its own. Choosing a template under "Tambah jadwal" copies its text and name into that date's report. It is a snapshot: later template edits or deletion do not change it, and replacing an existing date asks first. The template is kept.
- `DatedReportWorker` (every 30 minutes with a network, only while a report for today or later exists) posts one notification per date, from six hours before the send time (07.00 at the earliest for morning sends, one hour before for very early ones). It uses the server clock and refreshes it after a reboot or expiry; it never approves, arms or sends. Android may delay it.
- An `UNCERTAIN` result blocks a new schedule only for its own date in the screen too, matching `arm()`. `ARMED` and `CLAIMED` still block everything.

## Latest timezone correction

The trusted instant remains authenticated `/system/time.data.datetime`; deadlines and report date use the internship placement province/regency in `/users/me`, not provider default zone, device timezone, domicile, or current GPS. Mapping WIB/WITA/WIT follows BMKG regional coverage. Unknown/malformed/conflicting placement codes block scheduling. Cached pre-placement clocks are invalidated; detected zone changes cancel the old dated authorization and require a new review. A mismatch between the API home date and placement date remains unknown/fail-closed; this does not prove provider cutoff rules differ per province.

References: https://www.bmkg.go.id/tanda-waktu and https://stageof-balikpapan.bmkg.go.id/geofisika/tanda-waktu . First-party profile fields and regional code format were observed in shipped chunks `B_BCN9w1.js`, `Cpr9fSlH.js`, `DxClMAiZ.js`; unauthenticated `/regions/provinces` returns401, not a verified live account code sample.

## Acceptance

- Native screen saves user-authored named templates of activity, lesson, obstacles (each100..5000 trimmed UTF16 chars). No generated/fake activity, location, seeded template or credential.
- The user chooses or writes a real report for one date and authorizes that dated PRESENT report: by saving it for a later date (0.24.0), or in the review dialog for today. No recurring consent across dates or accounts.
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

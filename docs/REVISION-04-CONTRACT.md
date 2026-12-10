# Revision 0.4 — reference UI, location, notifications

Latest user request: check/fix calendar and submitted detail to match original MagangHub, investigate repeated location error, show Android notifications for approvals and all official inbox types.

## Acceptance
- Calendar uses first-party internship monthly periods anchored on internship_start_date, clipped at end_date; no generic calendar month substituted. Previous/next period, exact selected date, official participant status markers and legend, off-days/official holidays; unknown stays unknown, no fake account records. Empty dates may open detail but repository retains new-report/revision/date authorization.
- Submitted report opens static detail card with date, actual approval/log status, attendance and labeled complete text. No GPS permission banner, disabled editor, minimum-character helpers, consent or send controls in read-only detail. New/draft/revision keep native editor.
- Foreground location notices derive from actual permission/provider/request/fix/error state. Fresh nonmock coordinates required; fix expiry/revocation/provider-off never enable submission. No synthetic/cached stale location fallback. Distinguish approximate permission from precise, denied from unrequested, provider-off from timeout, acquired from no fix. Background auto-submission still requires its separate permission.
- Authenticated official own inbox is source of notification events if its contract is proven. Native visible system notifications have permission/channel checks, session/account isolation, stable dedupe and safe navigation. Do not mark notifications read merely by polling. Do not invent support for native FCM; first-party Web Push/VAPID is not Android-native push registration. Any periodic polling fallback must be explicitly labeled not realtime and not guarantee delivery under force stop/Doze/OEM.
- Tests first, RED domain failure observed, then minimal implementation, GREEN unit/instrumentation/visual screenshots. No real attendance mutation, no real credentials in QA/source/artifacts. Build in GitHub Actions; local free-space reserve1GiB.
- Preserve prior releases and official data. Compare signing certificate; do not promise direct upgrade if runner debug keys differ.

## Source ownership
- Parent: AttendanceRepository/Models, new AttendanceHistoryPolicy/AttendancePresentation, HistoryActivity, notification integration, docs/CI.
- Detail/GPS child: AttendanceActivity, AttendanceLocationPolicy and focused tests only.
- Research child: read-only source/API contract discovery.

## Shared UI interface planned (parent implements after RED)
`AttendancePresentation.status(status: String, approvalStatus: String, logState: String): ReportStatus` with `ReportStatus(key: String, label: String, marker: String, color: Int)`; keys approved/approvedLeave/absent/rejected/pending/revision/revisionSubmitted/empty/holiday. Uses exact first-party participant precedence in Dj-UBjbN.js. Android color int literals, no dependency on Context. Detail child can call this once implemented; initially tests use fixture states directly.
`AttendanceDay` retains existing first four fields, adds trailing `approvalStatus: String = ""`.

## Notification transport conclusion
First-party `BmYVr4cj.js` + `official-sw.js` prove browser Web Push only: VAPID public key, subscription `{endpoint,keys:{p256dh,auth},user_agent}`, same-origin action URL. No verified native FCM registration or universal inbox/unread/event-log API. Do not manufacture subscriptions or send FCM tokens to a Web Push endpoint.

Native scope is explicit opt-in read-only polling every30minutes via WorkManager (and check-now), independent of attendance-complete suppression. Compare own review data and enabled `/users/announcements`, use visible Android high-importance channel. Initial sync is a silent baseline; only subsequent changed/new eligible states notify. Dedupe per account/session, retry delivery after denied/disabled notification permission without pretending it posted, clear on logout. All available known announcement types may be displayed; this is not proof all backend events are covered. Android/Doze/force-stop/OEM restrictions and missing server event history remain delivery limits.

Interfaces: `ReviewMonitorRepository.snapshot(): ReviewMonitorSnapshot(accountId,sessionVersion,states,notices)`; `ReviewNotice(id,title,body,date)`; `ReviewNotificationPolicy.events(previous: Map<String,String>?,current: Map<String,String>): List<String>`; `ReviewNotifications(context).show(id,title,body,date):Boolean`; `ReviewNotificationStore.apply(accountId,version,current,deliver):List<String>` and `.clear()`. Never persist report bodies or credentials in notification history; keep dedupe keys/account namespace hashed and no private raw account identifiers.

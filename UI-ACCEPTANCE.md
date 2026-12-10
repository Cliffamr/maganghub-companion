# Native UI acceptance — official-reference revision

Design read: reproduce the official MagangHub participant dashboard/form/history using Android native views. Authoritative user correction replaces linen/cacao design. First-party CSS and public user-manual screenshots are visual references, not account fixtures or proof of affiliation.

## Visual and navigation

- Page #E9EEF5, white surfaces, #DCE5F3 borders, primary #0759D8, native system sans fallback to official Inter/Lato/Helvetica stack.
- Home follows official hierarchy: own name/company if authenticated; policy notice; Hari Ini/date/period/status badge; circular status illustration; title/support; large action; server-zone 23.59 notice; Informasi Aktivitas. Unknown data is unknown; no invented announcements/counts/profile/statistics.
- Beranda/Riwayat/Perkembangan/Akun labels follow shipped official shell. Added reminder configuration is explicitly a companion feature.
- Launcher uses unmodified official MagangHub assets, source/hash in docs/LOGO-SOURCE.md. Always keep unofficial companion disclosure.
- Do not claim pixel-identical without side-by-side screenshots at matching viewport/font scale. System rendering, safe insets and accessibility may differ.

## Functional acceptance

- Status ID `0x1001`; primary ID `0x1002` opens `AttendanceActivity`, not WebView; reminder switch ID `0x1003` defaults off.
- Form/history are native. Only SSO uses official `LoginActivity` WebView. No lifecycle/background/test attendance submissions.
- Manual native form: status, three report fields, original GPS consent/current fix, checkbox, review dialog, one explicit send, server validation and readback. Existing logs readonly unless allowed draft/revision. Uncertain response never displays success or retries automatically.
- Form inputs survive rotation without logging or persistent draft storage. Unknown/auth/network/schema/clock/survey failures fail closed.
- History uses only own API data within stated current-month scope. No fabricated rows or silent partial pagination.
- Reminder every30min best-effort; alarm23.29 server-account time, snooze10min, stop/dismiss. No phone-clock/manual-timezone replacement.
- Status checks off-main; session generation prevents logout races. Token-only expiry requires login again.
- Notification permission13+, exact alarm access31+, channel sound/DND honored. No forced battery whitelist. Test alarm is explicit and bounded60sec.
- Logout confirmation clears local session/WebView/reminders, not official account/history/database.
- Native controls, accessible labels, touch targets48dp, readable scaling, scroll and system-bar insets.

## Evidence

Python regression checks cover shell/launcher routes. JVM policy tests cover trusted status/server time/attendance validation. Instrumentation must launch UI, navigate primary action, prove no WebView in form/history, capture actual native screenshots with test-only fixture data, and never send a real attendance. Live SSO/GPS/account writes are separate unverified device acceptance, not implied by emulator success.

# Magang Pengingat: native UI direction

Approved scope: correct audit `anti-slop/audit-001-2026-12-11.md` findings1-9, following the user's "gas perbaiki". Anti-slop mode remains AFTER; this is the approved correction phase, not an unapproved new theme.

Source filter: miqdadbadjuber/anti-slop `aff9f88931fd0b168d4d350e6a94c17cd9682c7e`, core/UI/layoutmobile/human. Palette/reference identity comes from existing first-party MagangHub screenshots and `NativeUi`. No new logo, avatar, photography, generic illustration, route or external font.

## Design read and dials

Android daily internship reporting for participants, a calm administrative notebook centered on today's verified status and the user's next safe action.

ENERGY1 / RHYTHM2 / MOTION1. Calm headings; varied grouping follows task importance; native pressed/focus feedback only, no decorative loops or transitions.

## Reasons and tokens

- Keep primary blue `#0759D8`: established first-party reference and primary-action identity, not a generic gradient. Restrict filled emphasis to the job of the current screen.
- Keep page `#E9EEF5`, white surfaces and ink `#101828`: preserve visual continuity with the working native app. Darken secondary text and input/focus boundaries where measured contrast requires it. Separate control borders from decorative dividers.
- System sans-serif in sp: offline, respects Android accessibility sizing, no new download or dependency. Page title about24sp, section18sp, body15-16sp, helpers13sp. Scale layout with content, not clipping or tiny font fallback.
- Outer mobile gutters12-16dp, small field gaps8dp, section gaps16-20dp: related content stays together, unrelated tasks visibly separate. Calendar may reduce nested gutters to preserve44dp targets on320dp rather than squeeze text.
- Radius: inputs/buttons10-12dp, grouped surfaces14-16dp, real avatar/status geometry retained. Cards group related information, not every secondary menu action. No universal floating elevation.
- One focal point: today's status/action on Home; entered report on Attendance; editor on Templates; selected date on History; readable account/server/device status on Diagnostics.
- Error information sits by the field plus an announced summary. Neutral fields before interaction, error after invalid input interaction/attempt, existing validation remains authoritative.
- All touch actions minimum44dp, prefer48dp, wrap text and reflow horizontal actions on narrow/large-font layouts. System/IME safe areas reserve actual room; footer/last action remains reachable.
- Native ripple/pressed state and visible focus are information that an action is targeted, not decoration. Custom native action containers expose correct role/name/selected state.
- Back navigation uses the existing left-arrow icon beside the page title, no full-width or outlined text button. Keep an accessible48dp touch target and native focus/pressed feedback; the visual must not compete with the primary action. Explicit user correction after0.6.1.
- Date, attendance symbols, report status and real placement time provide identity. They stay tied to verified data; no fake metrics, sample identities or testimonial assets enter production.

## Approved follow-up: combined UI003

The user's additional references cover Akun, Uang Saku, Evaluasi Bulanan and Kurikulum; the explicit night-mode request adds Sistem/Terang/Gelap. Keep the first-party blue identity and ENERGY1/RHYTHM2/MOTION1. Light mode retains current colors; dark mode uses neutral dark surfaces, readable secondary text/statuses and native themed dialogs/editors. Theme follows the system by default and stores only a local appearance preference.

Separate identity, placement and connection groups; group stipend readiness separately from its submission window; use compact48dp accessible period arrows and full wrapping dates across all three period screens; give each curriculum/assessment item a nonduplicated heading, metadata and value. Preserve unknown states and all source content rather than copying live values from reference images. No new remote photo support is implied.

Build cadence: batch the approved changes, run focused tests internally, then one final full/matrix/upgrade gate and one release. Do not send or publish an APK for each minor correction. Candidate0.7.0/code12 replaces public0.6.2 without uninstall; persistent signer and encrypted data must survive. Failed tests can require another internal verification, never an automatic public release.

## Preserved boundaries

No change to API payload/status enums, credentials, authenticated time/placement zones, GPS acquisition/freshness, draft/template encryption/ownership, scheduled authorization, uncertainty/no-retry, explicit send/import/delete/logout confirmation. Existing exact functional labels and routes remain unless a scoped copy punctuation fix requires an assertion update. All feature rendering native except hosted SSO authentication.

## Acceptance

Observe focused RED before production UI correction; verify source-specific GREEN, screenshot ordinary/narrow320dp/font2.0 states, native keyboard focus and input/IME reachability. Existing full JVM/native/release/upgrade gates remain required. Reuse stable signing; version0.6.1/code10 intended. Upgrade data retention must not require uninstall from0.6.0. Device/provider/OEM acceptance remains separate.

Delivery includes before/after native screenshots, an element-action evidence list, correction mapping for findings1-9, and all four anti-slop Delivery Gate blocks. Mark any scope not run honestly; no claim of pixel identity or full real-account acceptance from fixtures.

## Approved follow-up: UI polish (visual hierarchy, same identity)

User request: make the UI/UX more attractive. Scope chosen: large polish with identity kept. Palette, labels, IDs, routes, payloads and policies are unchanged; no new asset, font, dependency or animation (MOTION1).

- Shared tokens in `NativeUi`: `BRAND_DEEP #0546B0` (gradient end, white text 8.4:1), `WARNING_TINT`, `DANGER_TINT`. Cards radius 20 with a 2dp soft lift in light mode (no shadow in dark). Primary buttons use a vertical brand gradient, 52dp; secondary buttons are tonal (tint fill, hairline border) instead of heavy outlines. Control radius 14.
- New shared pieces: `chip` (status pill), `sectionTitle` (accent bar + heading), `infoRow` (label/value that wraps), plus line icons `check-circle`, `alert`, `edit`, `send`, `calendar-check`.
- Home: "Hari Ini" is one hero card. Brand header carries date/period/status label; body shows a 72dp status icon that follows the verified status, status text, support text, the primary action and the 23.59 server-zone strip. `STATUS_ID`, `PRESENCE_ID` and `ENABLED_ID` stay. Bottom navigation uses a pill for the selected tab and a subtle top lift; the container still wraps content.
- History: the selected date is the filled focal circle; today is a ring; the day card shows a tinted status pill. Status symbols and legend remain the official data identity.
- Attendance form: grouped under "Kehadiran dan lokasi" and "Laporan harian" headings; field radius 14. Validation, gating, GPS and send flow are untouched.
- New token contrast checked offline (all >= 4.5:1, light and dark). Layout/instrumentation evidence must still come from CI at 320dp, font 2.0, light and dark; nothing here claims it ran.

## Approved follow-up: 0.8.0 (session health, period summary, weekday templates)

User-approved batch, one gate and one release. Boundaries: no fake numbers, unknown stays explicit, every send still needs explicit per-day approval.

- Akun and Perkembangan show a "Ringkasan periode ini" card (`NativeUi.statRow` + `chip`). Counts come only from the verified official history of the current period up to today; load failure shows an error with "Coba lagi", never zeros. "Belum diisi" is separate from "Tidak hadir".
- Avatar shows a remote photo only when the profile carries an HTTPS kemnaker.go.id URL; fetched anonymously, memory only, no redirects, 2 MiB cap. Field name unverified; the initial avatar is the fallback.
- Template editor gains "Berlaku pada hari" (seven 48dp toggles, two rows). It labels a template; it never schedules or authorizes a send. Template picker shows the day label.
- Attendance form gains "Salin dari laporan sebelumnya" (only while the day has no log). It fills editable fields, unticks the statement, and asks before replacing typed text. Nothing is sent or armed.
- Session health notification: one quiet notification at most every 6 hours when the official token is expired and cannot be renewed. It is not an attendance status.

## Approved follow-up: 0.8.1 (session loss and restore)

User-approved: stop losing the local session and make recovery one visit to the official page. No change to palette, IDs or send policy.

- Akun "Koneksi akun" shows the last recorded cause when the session is unavailable and when a token renewal failed (plain sentence, no codes). Diagnosis gets two matching lines. Unknown causes print "Tidak tercatat", never a guess.
- When consent exists and the session is gone, the Akun text says to open "Masuk ke SIAPKerja"; the session is saved automatically for the same account once the dashboard loads, with a short toast. A different account still gets the explicit dialog.
- Kirim Otomatis gets a secondary "Jam kirim: HH.mm" button (24-hour picker, 00.00-23.50, default 23.00). The primary button, review text and consent sentence use the chosen time; an armed schedule keeps the time it was approved with.
- The 0.8.0 session-warning notification opens the official page directly when that consent exists.

## Approved follow-up: 0.8.2 (rejected token and false red fields)

- Home/Riwayat errors may append "Penyebab pembaruan token: …" (a recorded cause label, never a code, token or account id). No new screens, colours or IDs.
- Required text fields turn red only after the person touched and left them, or after a send attempt; a reload that disables or hides a field never marks it.

## Approved follow-up: 0.8.3 (Uang Saku diagnosis)

- Uang Saku error text may append "(kode: …)" (fixed-shape label, never a value). Diagnosis gets one matching line. No new screens, colours or IDs; the page stays read-only with no amounts.

## Approved follow-up: 0.9.0 (light glass + floating navigation)

User-approved: "glass ringan", floating capsule bottom navigation, short motion that follows the system setting, one release. This replaces the earlier no-animation rule (MOTION1) for these two cases only.

- Page backdrop: vertical gradient `PAGE` → `PAGE_END` (#E9EEF5 → #DCE6F6 light, #111827 → #0D1B33 dark). MUTED keeps >= 4.5:1 on both ends. Navigation bar uses `PAGE_END`.
- Glass surface (`NativeUi.glass`): 90% (light) / 85% (dark) fill with a bright rim instead of a grey border; no blur, so it is identical on every Android version. Used by shared cards, the History period switcher, the attendance location notice and the bottom navigation. Inputs and the calendar grid stay solid `SURFACE`.
- Bottom navigation: rounded 28dp glass capsule with 16dp side margins, still in the layout flow so it never covers content; targets stay >= 48dp.
- Motion: pressed buttons scale to 97% (120 ms) and the Home tab content fades in (150 ms), both skipped when system animations are off. No other animation (0.9.2 adds only the capsule slide highlight, same gate).
- 0.9.1: the period summary is a two-column tile grid (big number, small label); a zero count uses the neutral tone so colour only marks real items. Bottom-navigation labels stay on one line and shrink (12→9sp) instead of wrapping.
- 0.9.2: History carries the same capsule (shared `NativeUi.navigation`) with Riwayat selected, and tab switches between it and the home shell skip the activity transition. The capsule also accepts a horizontal slide: past touch slop it takes over the gesture, highlights the tab under the finger (haptic tick; scale only when system animations are on) and switches on lift; cancel restores the current tab. Taps and accessibility actions on each tab are unchanged.
- 0.10.0: home-screen widget "Laporan hari ini" (RemoteViews, light card #FFFFFF with first-party text colours, >= 4.5:1). It renders only `AppState.evaluate()` from the last official check plus its check time; unverified shows "Belum dapat diperiksa", signed out shows "Belum login". No name or personal data, no actions besides opening the app. Refreshed by an app-state preference listener in `MagangApplication` and `updatePeriodMillis` 30 min.
- 0.10.1: the widget receiver is exported (OEM pickers such as HyperOS list only exported providers) and guarded by `BIND_APPWIDGET`, so only the system can send to it. It has the launcher icon as `previewImage`. The Pengingat page offers "Tambahkan widget ke layar utama" via `requestPinAppWidget`, which the launcher confirms; the button is shown only when pinning is supported.
- 0.10.2: a refused pin request shows a toast. On Xiaomi devices (MIUI/HyperOS drop pin requests until "Pintasan layar utama" is allowed) the Pengingat page explains this and offers "Buka izin aplikasi" (MIUI permission editor, falling back to the app details screen).
- 0.10.2: the scheduled-result notification carries the stored outcome message (the same text as the Kirim Otomatis status), so a cancelled send states its reason; still VISIBILITY_PRIVATE.
- 0.11.0: the widget adds the server-clock date in its top label, a line for today's scheduled send (state and time; app-authored failure reason) shown only when one exists, and the reminder state with its window. Default size is two rows. It also refreshes on auto-submit store writes. Still local data only, no personal data.
- 0.12.0: the review monitor also tracks mentor monthly evaluation and the allowance status message as fixed-id fingerprints (`change:` status; alerts only on a change after a stored baseline, a failed read keeps the old baseline). Reminders get a fixed-time mode (up to 5 times, exact alarm, placement zone) beside the 30-minute interval; snooze unchanged. The daily report form gets an optional Gemini draft: the user's own API key encrypted with AndroidKeyStore, points and current fields sent from the phone to generativelanguage.googleapis.com, the result only fills the three fields and unchecks the declaration; it never sends.
- 0.13.0: colour pass. Brand blue #0759D8 stays the primary action colour. Adds a six-accent menu palette (blue, teal, violet, orange, green, rose; each fg/tint pair >= 4.5:1 in light and dark), a three-stop TL-BR page gradient (PAGE, PAGE_MID teal tint, PAGE_END violet tint), and a blue-to-indigo hero for "Hari Ini". Dark mode is retuned: page #0B1220, surface #16213A, faint glass rim instead of the white box, blue #8AB8FF. Status colours unchanged.
- 0.13.1: widget refresh. Card style gets a status-coloured 4dp accent bar, a 20sp title, a divider and a 24dp soft gradient card. A second layout, widget_status_clear, is a transparent style (20% black scrim, white text with shadow, light accent colours), chosen by the 'Widget transparan' switch on the reminders page and stored in app state, so the existing prefs listener re-renders placed widgets.
- 0.14.0: widget redesign to match HyperOS system widgets: black 28dp card, upper-case date line, 26sp white status, and the status colour on a 36dp round badge with a text glyph (check, dot, exclamation, dash; glyph on dark tint >= 7:1). Accent bar and divider removed; copy shortened. Transparent style keeps the same layout over the scrim with shadowed white text.
- 0.14.1: dialogs are themed once at the theme level (android:alertDialogTheme / timePickerDialogTheme): AppDialog and DarkDialog use the NativeUi surface, ink, muted and accent tokens on a 28dp rounded inset background, with sentence-case bold 48dp buttons. The AI draft dialog fields use the report field box; the password key field resets the typeface so the hint is not monospace. Dialog copy unchanged.
- 0.15.0: quick shortcuts. Static launcher shortcuts (res/xml/shortcuts.xml: attendance, history, ai) and the reminder notification's new "Isi sekarang" action all target the exported MainActivity with a "shortcut" extra, which MainActivity consumes once and routes to AttendanceActivity (today), AttendanceActivity with EXTRA_AI, or HistoryActivity. The exported set is unchanged; a static test pins every shortcut to MainActivity. The AI dialog auto-opens only where its button is usable and never sends.
- 0.15.1: scheduled-send GPS. freshGps uses a fresh last GPS fix (<=60 s, non-mock) or 1 s GPS updates until a valid fix or AutoSubmitPolicy.gpsBudgetMs runs out (time left in the 10-minute window minus a 60 s send margin, capped at 120 s; 0 fails early). The worker asks WorkManager for a best-effort location-typed foreground (SystemForegroundService typed location, not exported, FOREGROUND_SERVICE_LOCATION) while it waits; refusal is ignored. Failure reasons name the cause (GPS off, mock, no signal in N s). Still real GPS only, single send, no retry.
- 0.16.0: Uang Saku submitted-claim layout. AllowanceClaimView (pure) maps the existing repository rows into banner, calculation (payable/total, percent, weighted-view progress bar, green paid and red unpaid boxes, off-day note), per-date categories that expand in place (min 52dp, accessible description) and a masked account card. Repository, masking and the no-amount rule unchanged; readiness layout unchanged. NativeUi.LineIcon gains a drawn "bank" kind.
- 0.17.0: First-launch permission guide. PermissionOnboarding.missing (pure) lists notifications (33+), precise location, background location (29+) and exact alarms (31+); MainActivity shows one themed, non-cancelable dialog, then the background-location and exact-alarm steps in Android's required order. Every step can be skipped, with no retry loop; a one-time flag in its own prefs keeps it from returning. Instrumentation uses AppTestRunner, which sets the flag so existing screens are never covered.
- 0.18.0: "Kaca monokrom" style; see the 0.18.0 section below.
- 0.18.1: nav capsule press feedback. The pill moves to the touched tab on ACTION_DOWN and returns on cancel or a lift off the capsule; tabs keep only the focus ring (interactive(press = false)), so a pressed fill never shows next to the pill.
- 0.19.0: floating status card in the MainActivity dock/clock row (WidgetPresentation copy + today's autoLine, INK text, 48dp target; tap opens the form when pending, else Beranda); widget_background_mono when the style is mono and the widget is not transparent (setStyle refreshes the widget); AttendanceSummary.streak counts trailing approved work days in the period, skipping holidays and an unfinished today.
- 0.20.0: in-app updates. Akun gets a "Pembaruan aplikasi" card (installed version, "Termasuk pre-release (versi uji)" switch, default off, and a "Cek update" button); a daily WorkManager check (24 h, network, first run after 12 h) only notifies, on its own "Pembaruan aplikasi" channel, once per version. Source is this repo's GitHub Releases only. Download starts from an explicit "Unduh & pasang"; the APK must match its release's SHA256SUMS and have the same package, a higher versionCode and the same signer set before a PackageInstaller session with USER_ACTION_REQUIRED, so Android always confirms. New REQUEST_INSTALL_PACKAGES; the status receiver is not exported.

## Approved follow-up: 0.18.0 ("Kaca monokrom" style)

User-approved: a selectable style inspired by a monochrome music-player look, "monokrom dan biru tipis dengan liquid glass", light and dark, reaching every menu. No code, assets or logo from that project are used; only the design language. "Klasik" stays the default and is unchanged.

- Style preference `appearance/style` = classic | mono (Akun > "Gaya tampilan"); changing it recreates open screens like the night mode does.
- Tokens: `NativeUi.color(light, dark, monoLight, monoDark)`. Mono pages are flat (#F2F2F7 / #000000), surfaces #FFFFFF / #1C1C1E, ink black / white, muted #636366 / #A1A1A6, greys #E5E5EA / #2C2C2E for tints. Menu accents become ink on grey. Brand blue stays only for the primary action, selected dates and avatars; status green/red/orange unchanged. All text pairs >= 4.5:1 (GlassTintTest).
- Shapes: 24dp solid cards without rim, pill buttons, 30sp page titles, 32sp stat numbers, section titles without the blue bar, graphite "Hari Ini" hero.
- Liquid glass (`LiquidGlass`): on the tab screens the page scrolls full height under a floating dock. Android 12+ blurs the content behind it (RenderEffect, 24dp), then a 78% neutral tint, a bright top-left rim and a top sheen; older Android uses a 92% tint without blur. Dock labels are ink and the selected tab is a solid pill, so contrast never depends on the content behind. The scroll gets bottom padding equal to the dock, so the last row stays reachable. Tab targets stay >= 48dp; the slide gesture is unchanged.
- Dialogs: MonoDialog / MonoDarkDialog (28dp, grey surfaces).
- Widget and notifications are not styled by this choice.

## Approved follow-up: 0.24.0 (flat and quiet)

User feedback on 0.23.0: too rounded, and the floating dock is not clean. Direction taken with the UI/UX Pro Max guidance (flat design, one primary action per screen, state named in words, 48dp targets, 4/8dp rhythm). This section replaces the capsule, liquid-glass, pill and 20-30dp radius rules above, in both styles.

- Radii: cards 14 (`CARD_RADIUS`), controls and rows 10 (`CONTROL_RADIUS`), tags 6 (`TAG_RADIUS`), dialogs 16. Circles only for avatars, the status icon and calendar days. Buttons are flat fills, no gradient or shadow. Page title 26sp (mono) / 24sp (classic).
- Bottom bar (`TabBar`, `tabbedPage`): full width, solid surface, hairline on top, in the layout flow. Content never passes behind it. `LiquidGlass`, the status strip and the clock line above the tabs are gone; the server clock sits beside "Hari Ini" and today's schedule in the menu row "Kirim Otomatis".
- Kirim Otomatis (`ScheduleViews`): a "today" panel with the one next action, then "Jadwal kirim", "Template saya" and "Pengaturan" as hairline lists. "Jadwal baru" is its own page: report, date, time, save.
- Uang Saku (`AllowanceSimulationView`): one large estimate, the condition under it, then full amount, per day, approved so far, deductions, and who pays BPJS and tax. Deductions use the danger colour and a minus sign. The number is always labelled as an estimate. At narrow width or large text, values move below their labels.

## Approved follow-up: 0.24.1 (home opens with the last verified status)

User feedback: every opening showed "Mengecek laporan hari ini" for too long. Two causes: each resume threw away a status that was still valid, and the card waited for about eight reads in a row, most of which it does not show.

- `HomeStatusPolicy` decides the card. While a refresh runs it keeps the widget's own status: recorded attendance or a day off for today, or "belum diisi" while that server check is under 45 minutes old and this session already knows the survey gate. Anything else stays "Mengecek"; old data is still never turned into "belum diisi".
- A line under the status says how old it is: "Dicek 13.05", with "sedang diperbarui…" or "belum bisa diperbarui" when that applies. A refused session shows nothing remembered.
- `HomeReads`: profile, home, survey gate and server clock are read side by side and shown first, only after the own profile is verified. Warnings and the monthly activity summary follow; until then the page says "Memuat informasi aktivitas…", not that they failed.
- The same answers feed `OfficialApi.record`, so the separate check (three more reads) runs only when one of them is missing.

## Approved follow-up: 0.25.0 (Wi-Fi and mobile position when GPS has no signal)

The official web form asks the browser for a position (`enableHighAccuracy`, 12 s, up to 60 s old), which may come from Wi-Fi or the mobile network, and does not lock its send button on it. The app insisted on a GPS fix, so indoors a scheduled send could fail where the web form works. User-approved: accept the phone's own network position as well. This replaces "real GPS only" in the rules above; everything else about sending stays.

- One `LocationSearch` serves the manual form and the scheduled send. It listens to GPS and the network provider together. A GPS fix is used the moment it arrives.
- `LocationChoice` (pure): a network fix waits until GPS had its head start (6 of 12 s in the form; 30 s, at most half the budget, in the scheduled send). A fix rougher than 200 m is only used when the search ends. With GPS switched off there is no head start.
- Still refused: mock fixes, fixes without accuracy, fixes older than 45 s when picked (60 s at the send). A mock fix during the search also blocks the network fallback, so faking GPS cannot be worked around. No position means nothing is sent, unlike the web form.
- The form names the source and accuracy ("Dari Wi-Fi atau jaringan seluler, akurasi sekitar 40 m") and the review dialog repeats it before "Kirim". Rougher than 200 m is shown in the warning colour with advice to try again. A confirmed scheduled send names its source in the result.
- Precise location permission is still required, for both sources. No new permission.

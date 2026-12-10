# Native revision — latest user scope

User corrections authoritative: logo MagangHub asli; UI matching official web, not linen redesign; attendance form and history native, not PWA/WebView. SSO login only remains official WebView. Actual attendance mutation only explicit user review+confirm in APK, never during agent/CI QA. Server account /system/time authoritative date/zone/deadline, no phone-time/manual zone substitution. Existing reminder/alarm core retained.

## References (public official sources)

CSS and manual screenshots: `/root/.hermes/cache/scratch/maganghub-native-reference/`.
Official shipped JS snapshot: `/root/.local/share/maganghub-api-audit/19f96894790078df7b8415efba6d67f22da17a6d-production/source-snapshot/`.
Key source C4c648rq.js actual form; BRLUDiND.js active rules; Cx59KQA1.js survey blocker; Cpr9fSlH.js list/log helpers. No real credentials in project. Screenshots are official sample only, never ship fixture names/dates/counts as account data.

Visual tokens: font Inter/Lato/Helvetica/system; native system sans fallback acceptable if official Inter asset unavailable. Page #e9eef5; white surface; border #dce5f3; ink #101828 / #132252; muted #667085; primary blue from live official config resolve (~#005bff). Blue tint #edf4ff; green #15803d / #16a34a to #087f3f; tint green #e9f8ee; warning #b45309, tint #fff7e8. Radius surface18dp, control12dp, compact10dp; card padding18dp; main heading30sp/800, card20sp/700, subhead18sp/700, body16sp, small14sp. Header white/bottom fine border, native bottom navigation same official labels Beranda/Riwayat/Perkembangan/Akun where implemented. Extra Pengingat lives separate accessible menu/action; no invented statistics.

Home reference official today card: top calendar tile48dp, 'Hari Ini', date, internship period, active badge (only API known). Center illustration98dp circle; title18sp, support16sp centered; primaryCTA height62dp blue pending/greenfilled with icon+chevron; deadline box44+ dp blue border #cfe1fb 'Batas pengisian laporan hari ini pukul23.59 [server timezone]'. Unknown/logout are honest no fixtures. Native manual form: title 'Tambah laporan · [date]', location bordered notice, Kehadiran selector, three outlined textareas104dp with min100 char helper, exact confirmation checkbox, outlined Batal and primary Simpan dan Kirim.

## Ownership now (no overlap)

- Parent MainActivity.kt, resources/icons/font, NativeUi.kt shared helper, build/CI/manifest, reminder bug fixes and release.
- Agent data/policy owns AttendanceRepository.kt, AttendancePolicy.kt, optional AttendanceModels.kt and tests AttendancePolicyTest.kt, AttendanceRepositoryTest.kt. Do not edit OfficialApi or SessionVault or any other existing file.
- Agent forms owns AttendanceActivity.kt, HistoryActivity.kt plus tests NativeAttendanceInstrumentationTest.kt. No parent/helper/transport edits.

## Shared NativeUi interface parent will provide

`object NativeUi` functions:
- `fun dp(context:Context,n:Int):Int`
- `fun text(context:Context, value:String, size:Int=16, color:Int=INK, bold:Boolean=false):TextView`
- `fun column(context:Context):LinearLayout` vertical
- `fun card(context:Context):LinearLayout` white rounded18 border fine, padding18
- `fun button(context:Context,label:String,primary:Boolean=true,action:()->Unit):Button` min48 height font16 blue/white
- `fun space(context:Context,height:Int):View`
- `fun background(color:Int,radius:Int=12,context:Context,border:Int?=null):GradientDrawable`
- `fun icon(context:Context, kind:String, color:Int=BLUE, size:Int=24):View` kinds calendar,document,check,clock,home,history,account,bell,location,chevron,back,warning,refresh simple custom Canvas; no emoji.
- colors `PAGE`,`SURFACE`,`INK`,`MUTED`,`BLUE`,`BORDER`,`BLUE_TINT`,`GREEN`,`GREEN_TINT`,`DANGER` public vals.
System font set activity theme; no Compose/Tauri/React. All controls accessible, min48 touch, allow font scale+scroll+insets.

## Attendance data/repository interface

`class AttendanceRepository(context:Context)` blocking network methods (call off-main):
- `fun load(date:String?=null): AttendanceSnapshot` request GET /users/me (own profile), /system/time (same auth and AppState.recordServerClock), /users/me/home, /surveys, /attendances?participant_id=own.id&start_date=selected&end_date=selected&limit=100, /daily-logs?participant_id=own.id&date=selected&limit=100. Only own ID from own profile; never supplied intent participantId.
- `fun history(): List<AttendanceDay>` bounded month current official server date (or bounded current internship range) query ownID and no arbitrary IDs. No silent incomplete pagination; cap and explain if more. For form selected date only actual own selected record.
- `fun submit(snapshot:AttendanceSnapshot, input:AttendanceInput): SubmitResult` explicit caller UI only; fresh snapshot/reauth check immediately preceding request; session generation match; no auto retry mutation. Body/path from observed official code; handle timeout as uncertain then read back, not success unless verified content actually equals or authoritative new log exists. No live QA submit.
- `fun profile(): JSONObject` gets own /users/me data in memory (for home name/company/date, no PII durable cache/log). Or same profile via load.

Models agreed:
`data class AttendanceSnapshot(val date:String,val profile:JSONObject,val attendance:JSONObject?,val log:JSONObject?,val home:JSONObject?,val surveyBlocked:Boolean,val editable:Boolean,val blockReason:String,val sessionVersion:Long)`
`data class AttendanceInput(val status:String,val activity:String,val lesson:String,val obstacles:String,val leaveReason:String,val confirmed:Boolean,val latitude:Double?=null,val longitude:Double?=null,val locationElapsedMs:Long?=null)`
`data class AttendanceDay(val date:String,val status:String,val logState:String,val note:String)`
`data class SubmitResult(val confirmed:Boolean,val uncertain:Boolean,val message:String)`
`object AttendancePolicy { fun errors(snapshot:AttendanceSnapshot,input:AttendanceInput,nowElapsedMs:Long):List<String>; fun isEditable(profile:JSONObject, date:String, today:String, attendance:JSONObject?,log:JSONObject?,holiday:Boolean,surveyBlocked:Boolean):Boolean }`
profile request state no default ACTIVE: require user_type peserta, active internship start/end strict date covers current official date, participant_status active_internship!=false and no ended reason. final survey blocks if any blocks_attendance && type PARTICIPANT_END_OF_PROGRAM; if survey read fails fail closed not bypass. Home date match clock; selected historic only revision NEEDS_REVISION (no attendance status change), normal today only absent record OR draft log. No arbitrary past-date creation.
Statuses PRESENT,ON_LEAVE,ABSENT. PRESENT requires100 char each trimmed? Official JS .length, native trim then codePoints/UTF16 choose document; geo original fresh<=60s android Location.isMock false, finite/range valid. Revision/draft existing log does not require new location and attendance status locked. ON_LEAVE reason>=100; ABSENT explicit strong confirm. No other fields privileged approval.
Submit actual body:
- new PRESENT POST /attendances/with-daily-log {date,status,activity_log,lesson_learned,obstacles,latitude,longitude} (observed no state field).
- new ON_LEAVE/ABSENT POST /attendances {date,status,leave_reason,participant_id:own.id}.
- own DRAFT/NEEDS_REVISION log PUT /daily-logs/{ownLogId} {date,activity_log,lesson_learned,obstacles,state:SUBMITTED or REVISION_SUBMITTED}. Do not edit attendance status during revision.
- server validation authoritative; sanitize error bodies (field errors/messages okay no full payload/logs).

## Native form/history behavior

AttendanceActivity loads snapshot in executor, date optional Intent `date`; parent opens today no fixture. Shows original web style labels and confirmation; display active/survey/date/loading/errors. Date read-only. GPS explicit button Android LocationManager.getCurrentLocation on30+ or one-shot on26..29 with timeout12s, real permitted native coordinates <=60s, no invented coordinates/no submit until proven. Validation + confirmation dialog shows date/status, then disables double tap; request worker; success readback same account and cancel existing reminder/alarm appropriately. App user text retained across rotation/error until user cancel; avoid logging. No fake success; uncertain state says check history before retry. Never invoke submit from lifecycle/test/background.
HistoryActivity native current month rows with server state labels click owndate native detail/form; no fabricated history, unknown/offline/login empty states explicit. Both activities navigation native to parent; WebView only SSO LoginActivity. Survey required native shows reason; do not silently submit survey; unsupported gate explicit legitimate official fallback optional only explicit button (not used for normal attendance).

## Build/test constraints

No local SDK/JDK/emulator installs or downloads; free~2.3GiB reserve1GiB. CI parent compiles and runs emulator. Existing primary workflow no auto push, workflow_dispatch only. New policy tests first then CI RED through parent before implementation. Source writers isolated. Tests fixtures only tests. Existing Rust8+policy15 pass; runtime previous emulator timeout boot, APKtest0.1 delivered but no native form. New version0.2.0 code2 icon updated. Need screenshots + smoke real emulator with official-style UI before claim pixel-identical. No claim exact screenshot match without actual comparison.

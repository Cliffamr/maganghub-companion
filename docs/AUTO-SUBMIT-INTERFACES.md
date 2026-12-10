# Auto-submit integration interfaces

Read docs/AUTO-SUBMIT.md. New user authorization allows auto-send only for explicitly armed dated report. Minimum new PRESENT only, no draft/revision mutation in scheduledmode. No real production mutation in QA.

## Ownership
- Data agent owns AutoSubmitPolicy.kt, AutoSubmitStore.kt, AutoSubmitPolicyTest.kt, AutoSubmitStoreInstrumentationTest.kt only.
- UI agent owns AutoSubmitActivity.kt, AutoSubmitUiInstrumentationTest.kt only.
- Parent owns AutoSubmitRuntime.kt (scheduler,receiver,worker,GPS), all existing files/build/manifest/docs/CI/release/integration. No overlap.

## Exact data/policy signatures (data agent)
AutoSubmitPolicy.kt contains:
`data class ReportTemplate(val id:String,val name:String,val activity:String,val lesson:String,val obstacles:String)`
`data class ScheduledReport(val id:String,val date:String,val ownerId:String,val sessionVersion:Long,val templateId:String,val activity:String,val lesson:String,val obstacles:String,val state:String,val message:String)`
No default args in these constructors, simple10params for ScheduledReport.
`object AutoSubmitPolicy`:
- `fun templateErrors(name:String,activity:String,lesson:String,obstacles:String):List<String>` trim name1..80, each field100..5000UTF16, text user-authored only.
- `fun delay(clock:JSONObject?,date:String):Long?` trusted clock from AppState.serverClock has epoch_ms/timezone/today; date same exactstrict today, before23:00 returns elapsed delay >=0. At/after23:00 returnsnull for ARMING. Never phoneclock/nextday fallback. Match timezone real ZoneId and date epoch matches clock.today.
- `fun permits(report:ScheduledReport,snapshot:AttendanceSnapshot,clock:JSONObject?,currentVersion:Long):Boolean` report state ARMED or CLAIMED (runtimeclaims), snapshot server/date/owner/session same, snapshot.editable, home mandatorytrue typed date/has_attendance=false/is_holiday=false/is_scheduled_off_day=false, no existing attendance and no log, no survey; clock valid time23:00:00..23:09:59 (minute1380..1389), same date, inputs3lengths; no default missing fields. GPS handled repository at lastdispatch.

`class AutoSubmitStore(context:Context)`:
- `fun templates():List<ReportTemplate>` empty fresh, encrypted store20limit; corrupted failsclosed throwing appropriate exception rather than silentlyoverwrite; production no defaults/templates.
- `fun save(template:ReportTemplate)` validateUUID/id/text, update/insert20limit under process-wide SessionVault.SESSION_LOCK; use AndroidKeyStoreAESGCM separatealias/prefs; bounded blob1MiB; no logging/keyreusewithsession; check commit.
- `fun delete(id:String)` remove template; if currentARMED referencesid cancel it atomically. do not delete plan ifCLAIMED preserve uncertainty.
- `fun scheduled():ScheduledReport?` decrypt plan.
- `fun arm(report:ScheduledReport)` stateARMED only; validate dateUUIDownerfields/version+snapshot, current vault session required? UI checked already, store needs require SessionVault.hasSession() and version matching. refusal if existingCLAIMED or sameDATE/account terminalUNCERTAIN/CLAIMED/SENT to prevent duplicates (usercanmanuallyreadhistory). require persistedplan date/account exact.
- `fun claim(id:String,version:Long):ScheduledReport?` sameARMEDid/session; commits stateCLAIMED BEFOREnetwork; require livevaultsession/version, check date? purepolicy outside. One persistent claim across instances/process death. Never restartCLAIMED automatically.
- `fun finish(id:String,state:String,message:String)` only matchingCLAIMED id, statesSENT/FAILED/UNCERTAIN/SKIPPED; message generic <=512, no formtext/credentials. Do not resurrect iflogoutclear. Keep results local.
- `fun cancel()` ARMED=>CANCELLED; CLAIMED can'tundo write but canstateUNCERTAIN and runtime preflightmuststop ifnotCLAIMED. Notificationcopy 'permintaan yang sudah terkirim tidak bisa dibatalkan'. `fun clear()` removes both encryptedtemplates+plan ondisconnect; keymaybe retained okay.
SessionVault.SESSION_LOCK protects store+session races. No extraSQL/db/deps. At-rest rootJSON with templates andplan, immutablecopies. Do not edit SessionVault.

## Parent runtime signatures
`class AutoSubmitScheduler(context:Context)`:
- `fun schedule(report:ScheduledReport)` requires datedARMED, serverclock valid, timebefore23; WorkManager uniqueone-time + AlarmManager elapsed wakeup, no exactclaims. Permissions blocked message UI.
- `fun cancel()` cancels work+pendingAlarm only (storecancel separate).
- `companion object fun backgroundLocationAllowed(context:Context):Boolean` fine required;29+ background granted, earlierfine only.
`class AutoSubmitWorker` usesstoreclaim once ->freshrepo ->policy ->freshGPS ->repo.submitScheduled(snapshot,input){guard} ->storefinish notification, neverretry.
`AutoSubmitReceiver` ACTION_FIRE=dev.kalane.maganghub.AUTO_SUBMIT enqueuesunique worker; bootdoNOT guessclock/rearm automatically.
UI calls `AutoSubmitStore.cancel(); AutoSubmitScheduler.cancel()` oncancel.

## UI exact integration
Activitynative same NativeUi tokens, title 'Kegiatan & Kirim Otomatis', loadinglogoutstates. Forms template label/dropdown, title,name/activity/lesson/obstacles labels100min; save/edit/delete buttons, nofixture. Select template loadsfields. 'Gunakan di form presensi' opensAttendanceActivity extra 'template_id' (parentfills only newmanual afterownsnapshot).
'Jadwalkan23.00 HariIni': workerthreadrepo.load() getsserverclock+ownID; requireeditable/noattendance/nolog/homepending/surveyfalse, datebefore23; displayfull3report in reviewdialog + explicitcheckbox 'Saya mengonfirmasi kegiatan ini benar ... tanggal ... dan mengizinkan kirim otomatis23.00 ...' (can checkboxbeforebutton plusreview). Userpositive->newUUIDScheduledReport snapshotfieldsARMED ->store.arm->scheduler.schedule; ifschedulefail store.cancel.
Backgroundlocation education + fine/coarse runtime request first; separatebutton 'Izin lokasi latar' opensAPI30+appsettingsACTION_APPLICATION_DETAILS_SETTINGS, API29requestBACKGROUND separately. No autoclickpermissions, usermaydecline manualstillworks. Need POST_NOTIFICATIONS and exactspecialaccess links; allow inexact withwarning but requirebgGPSfine forautoarming. Ifdenied clearreasonalarmstillworks.
Statusplan showsdate/timezone/ARMED/CLAIMED/uncertain etc; cancelconfirm. Datedonlyno dailyrecurrence.
All PII/report arrays encrypteddisk only; no inputslogs. OffmainAPI/KeyStore? reads small okaylocal; asyncsaveprefer. rotation keep unsavedtext Bundle, nounintendedschedule onlifecycle.

## TDD sequencing
Parent creates reflectionpolicyRED first, executesCI before any newproductionclasses. Dataagent maywrite tests/discovery first but WAIT for parentsteer REDverified before production. UIagent writes reflection/intenttest first and WAIT same before production. LocalnoJVM/SDK, donotinstall. ParentfullCI aftersourcefinish. Returnhonestno localtestclaims.

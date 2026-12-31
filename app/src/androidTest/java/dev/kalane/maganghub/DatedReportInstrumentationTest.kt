package dev.kalane.maganghub

import android.content.Context
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Reports prepared for one date: encrypted text, approved ahead for later dates only. No login, network or attendance mutation. */
@RunWith(AndroidJUnit4::class)
class DatedReportInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store get() = AutoSubmitStore(context)
    private val today = "2026-12-10"
    private val tomorrow = "2026-12-11"
    private val id = "44444444-4444-4444-8444-444444444444"
    private val otherId = "55555555-5555-4555-8555-555555555555"
    private val owner = "11111111-1111-4111-8111-111111111111"
    private val activity = "kegiatan nyata fixture ".repeat(6).trim()
    private val lesson = "pelajaran nyata fixture ".repeat(6).trim()
    private val obstacles = "kendala nyata fixture ".repeat(6).trim()

    @Before fun reset() {
        SessionVault(context).clear()
        store.clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        DatedReportReminder(context).forget()
    }

    @After fun clean() {
        DatedReportReminder(context).cancel()
        AutoSubmitScheduler(context).cancel()
        store.clear()
        SessionVault(context).clear()
        Notifications(context).cancelAll()
    }

    private fun report(date: String = today, reportId: String = id) = DatedReport(reportId, date, activity, lesson, obstacles)

    private fun plan(source: DatedReport, date: String = source.date, text: String = source.activity) = ScheduledReport(
        "33333333-3333-4333-8333-333333333333", date, owner, AppState(context).sessionVersion,
        source.id, text, source.lesson, source.obstacles, "ARMED", "")

    /** Server time 22.00 WIB on [today]. */
    private fun session(datetime: String = "2026-12-10T15:00:00Z") {
        SessionVault(context).save("fixture-dated-token", "")
        clock(datetime)
    }

    /** A session whose account is known, as after the first successful load. */
    private fun account(datetime: String = "2026-12-10T01:00:00Z") {
        SessionVault(context).saveVerified("fixture-dated-token", owner)
        clock(datetime)
    }

    private fun approved(date: String = tomorrow, reportId: String = otherId) = report(date, reportId).copy(sendMinute = 20 * 60, approvedBy = owner)

    private fun clock(datetime: String = "2026-12-10T15:00:00Z") {
        val elapsed = SystemClock.elapsedRealtime()
        assertTrue(AppState(context).recordServerClock(
            JSONObject().put("data", JSONObject().put("datetime", datetime).put("timezone", "Asia/Jakarta")).toString(), elapsed, elapsed))
    }

    private fun refused(message: String, block: () -> Unit) {
        try { block() } catch (_: IllegalArgumentException) { return }
        fail(message)
    }

    @Test fun reportIsEncryptedSortedAndLimitedToOnePerDate() {
        store.saveDated(report(tomorrow, otherId))
        store.saveDated(report())
        assertEquals(listOf(today, tomorrow), store.dated().map { it.date })
        assertEquals(report(), store.dated().first())
        assertTrue("A prepared report is never a template", store.templates().isEmpty())
        assertNull("A prepared report is never an approval", store.scheduled())
        val raw = context.getSharedPreferences(AutoSubmitStore.PREFS, Context.MODE_PRIVATE).all.values.joinToString("|")
        listOf(activity, lesson, obstacles, tomorrow).forEach { assertFalse(raw.contains(it)) }
        refused("Second report for a date") { store.saveDated(report(today, "66666666-6666-4666-8666-666666666666")) }
        refused("Short text") { store.saveDated(report().copy(activity = "pendek")) }
    }

    @Test fun reportCanOnlyBeApprovedOnItsOwnDateWithItsOwnText() {
        session()
        store.saveDated(report())
        store.saveDated(report(tomorrow, otherId))
        refused("Tomorrow cannot be approved today") { store.arm(plan(report(tomorrow, otherId))) }
        refused("Tomorrow's text cannot be sent today") { store.arm(plan(report(tomorrow, otherId), date = today)) }
        refused("Changed text needs a new review") { store.arm(plan(report(), text = "teks lain ".repeat(20))) }
        assertNull(store.scheduled())
        store.arm(plan(report()))
        assertEquals("ARMED", store.scheduled()?.state)
    }

    @Test fun approvedTextIsLockedUntilCancelledAndDeletingRevokesIt() {
        session()
        store.saveDated(report())
        store.arm(plan(report()))
        val edited = report().copy(activity = "kegiatan yang diubah ".repeat(6).trim())
        refused("Approved text must not change silently") { store.saveDated(edited) }
        store.cancel()
        assertFalse("Cancelling takes the approval back", store.dated().single().approved)
        store.saveDated(edited)
        assertEquals(edited, store.dated().single())
        store.arm(plan(edited))
        store.deleteDated(id)
        assertTrue(store.dated().isEmpty())
        assertEquals("CANCELLED", store.scheduled()?.state)
    }

    @Test fun ownSendTimeIsKeptAndIsTheOnlyTimeThatCanBeApproved() {
        session()
        val evening = report().copy(sendMinute = 22 * 60 + 30, source = "Rapat mingguan")
        store.saveDated(evening)
        assertEquals("Time and template name survive storage", evening, store.dated().single())
        refused("Default 23.00 is not this report's time") { store.arm(plan(evening)) }
        store.arm(plan(evening).copy(sendMinute = 22 * 60 + 30))
        assertEquals(22 * 60 + 30, store.scheduled()?.sendMinute)
        refused("An approved time must not change silently") { store.saveDated(evening.copy(sendMinute = 23 * 60)) }
    }

    @Test fun leaveButtonsAndScheduleKeepOnlyTheApprovedReason() {
        clock()
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.window.decorView.findViewWithTag<View>("template_add").performClick()
                button(a) { it.isShown && it.text == "Izin" }!!.performClick()
                assertTrue(field(a, "reasonText").isShown)
                assertFalse(field(a, "activityText").isShown)
                assertTrue(shows(a, "Simpan dan jadwalkan"))
                button(a) { it.isShown && it.text == "Hadir" }!!.performClick()
                assertTrue(field(a, "activityText").isShown)
                assertFalse(field(a, "reasonText").isShown)
            }
        }
        session()
        val leave = DatedReport(id, today, "", "", "", leaveReason = lesson)
        store.saveDated(leave)
        assertEquals(leave, store.dated().single())
        val armed = plan(leave).copy(leaveReason = lesson)
        refused("Changed reason requires review") { store.arm(armed.copy(leaveReason = obstacles)) }
        store.arm(armed)
        assertEquals(lesson, store.claim(armed.id, armed.sessionVersion)?.leaveReason)
        assertNull(store.claim(armed.id, armed.sessionVersion))
        store.finish(armed.id, "SENT", "Izin terkonfirmasi.")
        assertTrue(store.dated().isEmpty())
    }

    @Test fun templateGetsItsOwnDateAndTimeAndStaysAvailable() {
        clock()
        val template = ReportTemplate("22222222-2222-4222-8222-222222222222", "Rapat mingguan", activity, lesson, obstacles)
        store.save(template)
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            scenario.waitFor("Template is listed") { a -> row(a, template.name) != null }
            scenario.onActivity { a ->
                assertTrue(row(a, "Tambah jadwal")!!.isShown)
                // Signing in now keeps the screen offline: only opening or resuming it asks the server.
                SessionVault(context).saveVerified("fixture-dated-token", owner)
                AutoSubmitActivity::class.java.getDeclaredMethod("placeTemplate", ReportTemplate::class.java, String::class.java, Int::class.javaPrimitiveType)
                    .apply { isAccessible = true }.invoke(a, template, tomorrow, 20 * 60)
            }
            scenario.waitFor("Template is placed on its date") { a -> row(a, "${template.name}. Jumat, 11 Des, pukul 20.00. Dijadwalkan") != null }
            val placed = store.dated().single()
            assertEquals("Saving for a later date approves exactly this text and time",
                DatedReport(placed.id, tomorrow, activity, lesson, obstacles, 20 * 60, template.name, owner), placed)
            assertEquals("The template itself stays", listOf(template), store.templates())
            assertNull("Nothing is set for sending before its date", store.scheduled())
            scenario.onActivity { a ->
                assertTrue("Schedules and templates share one page", views(a.window.decorView).any { it.isShown && it.isClickable && it.contentDescription?.toString() == template.name })
                row(a, "Jumat, 11 Des, ")!!.performClick()
            }
            scenario.onActivity { a ->
                assertTrue(row(a, "Jam kirim. 20.00")!!.isShown)
                assertTrue(row(a, "Isi dari template")!!.isShown)
                assertTrue("Says that it is sent without another approval", shows(a, "Sudah disetujui"))
                assertNull("Nothing to approve again", button(a) { it.text.startsWith("Setujui") })
                AutoSubmitActivity::class.java.getDeclaredMethod("writeDated", String::class.java, Int::class.javaPrimitiveType)
                    .apply { isAccessible = true }.invoke(a, "2026-12-12", 21 * 60)
                assertEquals("", field(a, "activityText").text.toString())
                assertTrue("A new date starts with the chosen time", row(a, "Jam kirim. 21.00")!!.isShown)
                AutoSubmitActivity::class.java.getDeclaredMethod("copyTemplate", ReportTemplate::class.java).apply { isAccessible = true }.invoke(a, template)
                assertEquals(activity, field(a, "activityText").text.toString())
                assertFalse("Still a dated report, not the template editor", field(a, "nameText").isShown)
            }
            assertEquals("Copying saves nothing by itself", 1, store.dated().size)
        }
    }

    @Test fun approvedDateOnlyOffersToCancelAndTheListSaysSo() {
        session()
        val evening = report().copy(sendMinute = 22 * 60 + 30)
        store.saveDated(evening)
        store.arm(plan(evening).copy(sendMinute = 22 * 60 + 30))
        // Without a session the screen stays offline; the stored approval is what is shown.
        SessionVault(context).clear()
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            scenario.waitFor("Approved date is listed") { a -> row(a, "Kamis, 10 Des, pukul 22.30. Disetujui") != null }
            scenario.onActivity { a -> row(a, "Kamis, 10 Des, ")!!.performClick() }
            scenario.onActivity { a ->
                assertTrue(button(a) { it.text.toString() == "Batalkan pengiriman" }!!.isShown)
                assertFalse("Approved text is locked", field(a, "activityText").isEnabled)
                for (label in listOf("Setujui kirim pukul 22.30", "Simpan, setujui nanti", "Simpan jadwal", "Hapus jadwal"))
                    assertFalse(label, shows(a, label))
            }
        }
        assertEquals("ARMED", store.scheduled()?.state)
    }

    /** A row is one target that is read as "title. detail. state. value"; text buttons are read by their label. */
    private fun row(activity: AutoSubmitActivity, part: String): View? = views(activity.window.decorView).firstOrNull {
        it.isClickable && it.isShown && (it.contentDescription ?: (it as? TextView)?.text)?.contains(part) == true
    }

    private fun shows(activity: AutoSubmitActivity, text: String) = views(activity.window.decorView).any { it is TextView && it.isShown && it.text.toString() == text }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    @Test fun approvalAheadNeedsTheSignedInAccountAndALaterDate() {
        clock("2026-12-10T01:00:00Z")
        refused("Nobody is signed in") { store.saveDated(approved()) }
        account()
        refused("Today is always approved separately") { store.saveDated(approved(today, id)) }
        refused("Another account cannot approve") { store.saveDated(approved().copy(approvedBy = "99999999-9999-4999-8999-999999999999")) }
        refused("The approved time must be fixed") { store.saveDated(approved().copy(sendMinute = null)) }
        assertTrue(store.dated().isEmpty())
        store.saveDated(approved())
        assertEquals("The approval survives storage", approved(), store.dated().single())
        assertNull("Nothing is set for sending yet", store.scheduled())
        val raw = context.getSharedPreferences(AutoSubmitStore.PREFS, Context.MODE_PRIVATE).all.values.joinToString("|")
        assertFalse("The account is stored encrypted", raw.contains(owner))
        val edited = approved().copy(activity = "kegiatan yang diubah ".repeat(6).trim())
        store.saveDated(edited)
        assertEquals("Saving a change approves the new text", edited, store.dated().single())
        store.clearSchedule()
        assertEquals("Logout keeps the text and takes the approval back", edited.copy(approvedBy = ""), store.dated().single())
        store.saveDated(edited)
        SessionVault(context).clear()
        SessionVault(context).saveVerified("fixture-other-token", "99999999-9999-4999-8999-999999999999")
        assertFalse("Another account does not inherit the approval", store.dated().single().approved)
    }

    @Test fun approvedReportIsSetOnItsOwnDateWithoutAskingAgain() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.grantRuntimePermission(context.packageName, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        automation.grantRuntimePermission(context.packageName, android.Manifest.permission.ACCESS_FINE_LOCATION)
        if (android.os.Build.VERSION.SDK_INT >= 29) automation.grantRuntimePermission(context.packageName, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            // 08.00 each time: the clock is known and no notice is due, so the check stays offline.
            fun check() = androidx.work.testing.TestWorkerBuilder<DatedReportWorker>(context, pool).build().doWork()
            account()
            store.saveDated(approved())
            store.saveDated(report())
            check()
            assertNull("Not its date yet, and today's own report was not approved", store.scheduled())
            clock("2026-12-11T01:00:00Z")
            check()
            val armed = store.scheduled()!!
            assertEquals(ScheduledReport(armed.id, tomorrow, owner, AppState(context).sessionVersion, otherId, activity, lesson, obstacles, "ARMED", "", 20 * 60), armed)
            val jobs = androidx.work.WorkManager.getInstance(context).getWorkInfosForUniqueWork(AutoSubmitScheduler.FALLBACK_WORK).get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals("Its send is really scheduled", 1, jobs.count { !it.state.isFinished })
            check()
            assertEquals("Set once", armed, store.scheduled())
            store.interrupt("Waktu server hilang.")
            assertEquals("CANCELLED", store.scheduled()?.state)
            check()
            assertEquals("A technical stop does not cost the approval", "ARMED", store.scheduled()?.state)
            store.cancel()
            check()
            assertEquals("The user's own cancel is final", "CANCELLED", store.scheduled()?.state)
        } finally { pool.shutdownNow() }
    }

    @Test fun oneAttemptUsesTheApprovalUp() {
        account("2026-12-11T12:00:00Z")
        store.saveDated(report(tomorrow, otherId).copy(sendMinute = 20 * 60))
        store.arm(plan(report(tomorrow, otherId)).copy(sendMinute = 20 * 60))
        assertTrue(store.dated().single().approved)
        val armed = store.scheduled()!!
        assertNotNull(store.claim(armed.id, armed.sessionVersion))
        store.finish(armed.id, "FAILED", "GPS belum mendapat sinyal.")
        assertFalse("Nothing tries again by itself", store.dated().single().approved)
    }

    @Test fun otherChangesKeepPreparedReportsAndConfirmedOneIsFinished() {
        session()
        store.saveDated(report())
        store.saveDated(report(tomorrow, otherId))
        val template = ReportTemplate("22222222-2222-4222-8222-222222222222", "Fixture", activity, lesson, obstacles)
        store.save(template)
        store.importTemplates(listOf(template.copy(id = "77777777-7777-4777-8777-777777777777", name = "Impor")))
        store.delete(template.id)
        assertEquals(2, store.dated().size)
        store.arm(plan(report()))
        val armed = store.scheduled()!!
        assertNotNull(store.claim(armed.id, armed.sessionVersion))
        store.finish(armed.id, "SENT", "Laporan terkonfirmasi.")
        assertEquals("Only the confirmed date is finished", listOf(tomorrow), store.dated().map { it.date })
        store.clearSchedule()
        assertEquals("Logout keeps the user's text, revokes approval", listOf(tomorrow), store.dated().map { it.date })
        assertNull(store.scheduled())
    }

    @Test fun reminderWorkerWaitsForTheDateAndStopsWhenNothingIsPrepared() {
        session()
        store.saveDated(report(tomorrow, otherId))
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            fun run() = androidx.work.testing.TestWorkerBuilder<DatedReportWorker>(context, pool).build().doWork()
            DatedReportReminder(context).schedule()
            assertEquals(1, active())
            run()
            assertEquals("Tomorrow's report is not announced today", "", DatedReportReminder(context).lastDate())
            assertNull("The reminder never approves", store.scheduled())
            store.deleteDated(otherId)
            run()
            assertEquals("No report, no background work", 0, active())
        } finally { pool.shutdownNow() }
    }

    private fun active(): Int {
        val manager = androidx.work.WorkManager.getInstance(context)
        val deadline = SystemClock.elapsedRealtime() + 5_000
        var count: Int
        do {
            count = manager.getWorkInfosForUniqueWork(DatedReportReminder.WORK).get(5, java.util.concurrent.TimeUnit.SECONDS).count { !it.state.isFinished }
            if (count == 0) return 0
            Thread.sleep(100)
        } while (store.dated().isEmpty() && SystemClock.elapsedRealtime() < deadline)
        return count
    }

    @Test fun datedEditorHasNoNameAndSavesOnlyForItsDate() {
        // A clock without a session keeps the screen offline.
        clock()
        store.saveDated(report(tomorrow, otherId))
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            scenario.waitFor("Saved date is listed") { a -> row(a, "Jumat, 11 Des, pukul 23.00. Perlu disetujui") != null }
            scenario.onActivity { a -> row(a, "Jumat, 11 Des, ")!!.performClick() }
            scenario.onActivity { a ->
                assertEquals(activity, field(a, "activityText").text.toString())
                assertFalse("A dated report has no name", field(a, "nameText").isShown)
                assertNull(button(a) { it.text.toString() == "Simpan template" })
                assertNull("A later date is approved by saving it", button(a) { it.text.startsWith("Setujui") })
                assertTrue("Signed out, so saving cannot approve", shows(a, "Belum bisa disetujui"))
                field(a, "activityText").setText("isi yang sudah disesuaikan ".repeat(5).trim())
            }
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                .executeShellCommand("screencap -p /sdcard/Download/native-dated-report.png")
            scenario.recreate()
            scenario.onActivity { a ->
                assertEquals("Unsaved text survives recreation", "isi yang sudah disesuaikan ".repeat(5).trim(), field(a, "activityText").text.toString())
                assertFalse(field(a, "nameText").isShown)
                button(a) { it.text.toString() == "Simpan jadwal" }!!.performClick()
            }
            scenario.waitFor("Edited text is saved") { store.dated().single().activity.startsWith("isi yang sudah") }
            scenario.waitFor("Saving returns to the list") { a -> row(a, "Tambah jadwal") != null }
            scenario.onActivity { a ->
                assertTrue(row(a, "Jumat, 11 Des, ")!!.isShown)
                assertEquals("", field(a, "activityText").text.toString())
            }
        }
        assertTrue(store.templates().isEmpty())
        assertNull(store.scheduled())
    }

    @Test fun approvalNotificationOpensTodaysReportOnly() {
        clock()
        store.saveDated(report(tomorrow, otherId))
        store.saveDated(report().copy(activity = "laporan khusus hari ini ".repeat(5).trim()))
        val intent = android.content.Intent(context, AutoSubmitActivity::class.java).putExtra(AutoSubmitActivity.EXTRA_DATED_TODAY, true)
        ActivityScenario.launch<AutoSubmitActivity>(intent).use { scenario ->
            scenario.waitFor("Today's report opens for review") { a -> field(a, "activityText").text.startsWith("laporan khusus hari ini") }
            scenario.onActivity { a ->
                assertTrue("Today can be reviewed", button(a) { it.text.toString() == "Setujui kirim pukul 23.00" }!!.isEnabled)
            }
        }
        assertNull("Opening never approves", store.scheduled())
    }

    private fun field(activity: AutoSubmitActivity, name: String) =
        AutoSubmitActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(activity) as EditText

    private fun button(activity: AutoSubmitActivity, match: (Button) -> Boolean): Button? {
        fun walk(view: View): Button? {
            if (view is Button && match(view)) return view
            if (view is ViewGroup) for (index in 0 until view.childCount) walk(view.getChildAt(index))?.let { return it }
            return null
        }
        return walk(activity.window.decorView)
    }

    private fun ActivityScenario<AutoSubmitActivity>.waitFor(message: String, condition: (AutoSubmitActivity) -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        var met = false
        while (!met && SystemClock.elapsedRealtime() < deadline) {
            onActivity { met = condition(it) }
            if (!met) Thread.sleep(50)
        }
        assertTrue(message, met)
    }
}

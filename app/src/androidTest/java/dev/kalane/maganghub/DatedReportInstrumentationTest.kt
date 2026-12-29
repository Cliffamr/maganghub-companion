package dev.kalane.maganghub

import android.content.Context
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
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

/** Reports prepared for one date: encrypted text, approved only on that date. No login, network or attendance mutation. */
@RunWith(AndroidJUnit4::class)
class DatedReportInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store get() = AutoSubmitStore(context)
    private val today = "2026-12-10"
    private val tomorrow = "2026-12-11"
    private val id = "44444444-4444-4444-8444-444444444444"
    private val otherId = "55555555-5555-4555-8555-555555555555"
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
        store.clear()
        SessionVault(context).clear()
        Notifications(context).cancelAll()
    }

    private fun report(date: String = today, reportId: String = id) = DatedReport(reportId, date, activity, lesson, obstacles)

    private fun plan(source: DatedReport, date: String = source.date, text: String = source.activity) = ScheduledReport(
        "33333333-3333-4333-8333-333333333333", date, "11111111-1111-4111-8111-111111111111", AppState(context).sessionVersion,
        source.id, text, source.lesson, source.obstacles, "ARMED", "")

    /** Server time 22.00 WIB on [today]. */
    private fun session(datetime: String = "2026-12-10T15:00:00Z") {
        SessionVault(context).save("fixture-dated-token", "")
        clock(datetime)
    }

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
        store.saveDated(report())
        store.cancel()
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

    @Test fun templateGetsItsOwnDateAndTimeAndStaysAvailable() {
        clock()
        val template = ReportTemplate("22222222-2222-4222-8222-222222222222", "Rapat mingguan", activity, lesson, obstacles)
        store.save(template)
        ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
            scenario.waitFor("Template is listed") { a -> button(a) { it.text.startsWith(template.name) } != null }
            scenario.onActivity { a ->
                assertTrue(button(a) { it.text.toString() == "Tambah jadwal" }!!.isShown)
                AutoSubmitActivity::class.java.getDeclaredMethod("placeTemplate", ReportTemplate::class.java, String::class.java, Int::class.javaPrimitiveType)
                    .apply { isAccessible = true }.invoke(a, template, tomorrow, 20 * 60)
            }
            scenario.waitFor("Template is placed on its date") { a -> row(a, "Jumat, 11 Des 2026, pukul 20.00")?.text?.contains(template.name) == true }
            val placed = store.dated().single()
            assertEquals(DatedReport(placed.id, tomorrow, activity, lesson, obstacles, 20 * 60, template.name), placed)
            assertEquals("The template itself stays", listOf(template), store.templates())
            assertNull("A date and time is not an approval", store.scheduled())
            scenario.onActivity { a ->
                assertTrue("Schedules and templates share one list", button(a) { it.text.startsWith(template.name) }!!.isShown)
                row(a, "Jumat, 11 Des 2026")!!.performClick()
            }
            scenario.onActivity { a ->
                assertTrue(button(a) { it.text.toString() == "Jam kirim: 20.00" }!!.isShown)
                assertTrue(button(a) { it.text.toString() == "Isi dari template" }!!.isShown)
                AutoSubmitActivity::class.java.getDeclaredMethod("writeDated", String::class.java, Int::class.javaPrimitiveType)
                    .apply { isAccessible = true }.invoke(a, "2026-12-12", 21 * 60)
                assertEquals("", field(a, "activityText").text.toString())
                assertNotNull("A new date starts with the chosen time", button(a) { it.text.toString() == "Jam kirim: 21.00" })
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
            scenario.waitFor("Approved date is listed") { a -> row(a, "Kamis, 10 Des 2026, pukul 22.30")?.text?.contains("Sudah disetujui") == true }
            scenario.onActivity { a -> row(a, "Kamis, 10 Des 2026")!!.performClick() }
            scenario.onActivity { a ->
                assertTrue(button(a) { it.text.toString() == "Batalkan pengiriman" }!!.isShown)
                assertFalse("Approved text is locked", field(a, "activityText").isEnabled)
                for (label in listOf("Setujui kirim pukul 22.30", "Simpan, setujui nanti", "Simpan jadwal", "Hapus jadwal"))
                    assertNull(label, button(a) { it.text.toString() == label })
            }
        }
        assertEquals("ARMED", store.scheduled()?.state)
    }

    private fun row(activity: AutoSubmitActivity, start: String) = button(activity) { it.text.startsWith(start) }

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
            scenario.waitFor("Saved date is listed") { a -> row(a, "Jumat, 11 Des 2026, pukul 23.00") != null }
            scenario.onActivity { a -> row(a, "Jumat, 11 Des 2026")!!.performClick() }
            scenario.onActivity { a ->
                assertEquals(activity, field(a, "activityText").text.toString())
                assertFalse("A dated report has no name", field(a, "nameText").isShown)
                assertNull(button(a) { it.text.toString() == "Simpan template" })
                assertNull("A future report cannot be approved yet", button(a) { it.text.startsWith("Setujui") })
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
            scenario.waitFor("Saving returns to the list") { a -> button(a) { it.text.toString() == "Tambah jadwal" }!!.isShown }
            scenario.onActivity { a ->
                assertTrue(row(a, "Jumat, 11 Des 2026")!!.isShown)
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

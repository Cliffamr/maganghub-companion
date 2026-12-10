package dev.kalane.maganghub

import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Reference-only holiday fixtures. No account, provider, GPS, or attendance mutation. */
@RunWith(AndroidJUnit4::class)
class HolidayHistoryInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Before fun isolateAccount() { SessionVault(context).clear() }
    @After fun clearAccount() { SessionVault(context).clear() }

    @Test fun scheduledSundayShowsReferenceCardWithoutOpeningReport() {
        val monitor = instrumentation.addMonitor(AttendanceActivity::class.java.name, null, true)
        try {
            ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.renderHistorySnapshot(snapshot(listOf("SUNDAY")))
                    select(activity, "2026-12-13")
                    assertHolidayCard(activity, "Jadwal libur posisi (Minggu)", "Jadwal libur posisi")
                    assertEquals("Holiday selection must stay in History, not launch the report editor", 0, monitor.hits)
                    assertTrue(cell(activity, "2026-12-13").isSelected)
                    assertFalse(cell(activity, "2026-12-10").isSelected)
                    assertTrue(cell(activity, "2026-12-10").contentDescription.toString().contains("hari ini"))
                    assertFalse("Selected holiday must not announce report opening", cell(activity, "2026-12-13").contentDescription.toString().contains("Buka detail laporan"))
                }
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    views(activity.window.decorView).filterIsInstance<ScrollView>().first().fullScroll(View.FOCUS_DOWN)
                }
                capture("scheduled-holiday-reference.png")
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    @Test fun placementOffDayUsesItsActualWeekdayNotHardcodedSunday() {
        ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderHistorySnapshot(snapshot(listOf("FRIDAY")))
                select(activity, "2026-12-11")
                assertHolidayCard(activity, "Jadwal libur posisi (Jumat)", "Jadwal libur posisi")
            }
        }
    }

    @Test fun officialHolidayIsNotMislabelledAsPlacementOffDay() {
        ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderHistorySnapshot(snapshot(emptyList(), setOf("2026-12-11")))
                select(activity, "2026-12-11")
                assertHolidayCard(activity, "Hari libur resmi", "Kalender hari libur resmi")
                assertFalse(texts(activity).any { it.contains("Jadwal libur posisi") })
            }
        }
    }

    @Test fun unscheduledSundayStillOpensDateInsteadOfAssumingWeekendHoliday() {
        val monitor = instrumentation.addMonitor(AttendanceActivity::class.java.name, null, true)
        try {
            ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.renderHistorySnapshot(snapshot(emptyList()))
                    select(activity, "2026-12-13")
                    assertEquals("No off_days means no inferred Sunday holiday", 1, monitor.hits)
                }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    @Test fun staleSessionCannotSelectHolidayOrRetainItsCard() {
        ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.renderHistorySnapshot(snapshot(listOf("SUNDAY")))
                val staleCell = cell(activity, "2026-12-13")
                AppState(context).bumpSessionVersion()
                staleCell.performClick()
                assertFalse(texts(activity).any { it == "Jadwal libur posisi (Minggu)" })
                assertTrue(texts(activity).any { it.contains("Login resmi diperlukan") })
            }
        }
    }

    private fun snapshot(offDays: List<String>, holidays: Set<String> = emptySet()): AttendanceHistorySnapshot {
        val profile = JSONObject().put("internship_start_date", "2026-11-16")
            .put("internship_end_date", "2026-12-15").put("off_days", JSONArray(offDays))
        return AttendanceHistorySnapshot(listOf(AttendancePeriod("2026-11-16", "2026-12-15")), 0,
            profile, "2026-12-10", emptyList(), holidays, AppState(context).sessionVersion)
    }

    private fun assertHolidayCard(activity: HistoryActivity, description: String, source: String) {
        val labels = texts(activity)
        for (label in listOf("Hari Libur", "Hari libur", description, "Sumber", source,
            "Pengisian", "Kehadiran dan laporan harian tidak perlu diisi.")) {
            assertTrue("Missing holiday reference text: $label", label in labels)
        }
        assertFalse("Holiday has no report CTA", "Buka detail" in labels)
        assertFalse("Holiday has no report inputs", views(activity.window.decorView).any { it is EditText })
        assertFalse("Holiday has no GPS/editor/send controls", labels.any {
            it.contains("Tambahkan lokasi") || it.contains("Simpan dan Kirim") || it.contains("Minimal 100 karakter")
        })
    }

    private fun select(activity: HistoryActivity, date: String) { assertTrue(cell(activity, date).performClick()) }
    private fun cell(activity: HistoryActivity, date: String): View = views(activity.window.decorView).first {
        it.contentDescription?.toString()?.startsWith("$date,") == true && it.isClickable
    }
    private fun texts(activity: HistoryActivity) = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private fun capture(name: String) {
        instrumentation.waitForIdleSync()
        val automation = instrumentation.uiAutomation
        for (command in listOf("mkdir -p /sdcard/Download", "screencap -p /sdcard/Download/$name")) {
            automation.executeShellCommand(command).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        }
        val size = automation.executeShellCommand("stat -c %s /sdcard/Download/$name").use {
            ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().toString(Charsets.UTF_8).trim().toLongOrNull()
        }
        assertTrue("Holiday screenshot must exist", size != null && size > 0)
    }
}

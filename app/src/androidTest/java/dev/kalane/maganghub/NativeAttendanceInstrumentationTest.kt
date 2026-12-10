package dev.kalane.maganghub

import android.content.Context
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.uiautomator.UiDevice
import java.io.File
import org.json.JSONObject
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeAttendanceInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun isolateAccount() {
        SessionVault(context).clear()
    }

    @After
    fun clearAccount() {
        SessionVault(context).clear()
    }

    @Test
    fun attendanceFormShowsNativeFieldsAndOfflineGuard() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertNotNull(activity.findViewById<TextView>(AttendanceActivity.ID_TITLE))
                assertNotNull(activity.findViewById<Spinner>(AttendanceActivity.ID_STATUS))
                assertNotNull(activity.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY))
                assertNotNull(activity.findViewById<EditText>(AttendanceActivity.ID_LESSON))
                assertNotNull(activity.findViewById<EditText>(AttendanceActivity.ID_OBSTACLES))
                assertNotNull(activity.findViewById<Button>(AttendanceActivity.ID_LOCATION))
                assertNotNull(activity.findViewById<Button>(AttendanceActivity.ID_SUBMIT))
                val state = activity.findViewById<TextView>(AttendanceActivity.ID_STATE).text.toString()
                assertTrue(state.contains("Login resmi diperlukan", ignoreCase = true) || state.contains("offline", ignoreCase = true))
                assertFalse(activity.findViewById<Button>(AttendanceActivity.ID_SUBMIT).isEnabled)
                assertTrue(activity.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).visibility != View.VISIBLE)
                assertNoWebView(activity.window.decorView)
            }
        }
    }

    @Test
    fun fixtureSnapshotRendersNativeFormAndSavesEvidenceWithoutPosting() {
        ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                activity.renderSnapshot(
                    AttendanceSnapshot(
                        date = "2026-08-11",
                        profile = JSONObject().put("user_type", "peserta"),
                        attendance = JSONObject().put("status", "PRESENT"),
                        log = JSONObject(),
                        home = JSONObject(),
                        surveyBlocked = false,
                        editable = true,
                        blockReason = "",
                        sessionVersion = 1L
                    )
                )
                assertTrue(activity.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).visibility == View.VISIBLE)
                assertNotNull(activity.findViewById<CheckBox>(AttendanceActivity.ID_CONFIRM))
                assertTrue(activity.findViewById<Button>(AttendanceActivity.ID_SUBMIT).text.toString().contains("Simpan dan Kirim"))
                assertNoWebView(activity.window.decorView)
                assertFalse(activity.findViewById<Button>(AttendanceActivity.ID_SUBMIT).isEnabled)
            }
            scenario.recreate()
            scenario.onActivity { activity ->
                assertTrue("Rotation without a session must not reveal editable report fields", activity.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).visibility != View.VISIBLE)
                assertFalse(activity.findViewById<Button>(AttendanceActivity.ID_SUBMIT).isEnabled)
                activity.renderSnapshot(AttendanceSnapshot("2026-08-11", JSONObject().put("user_type", "peserta"), null, null, null, false, true, "", 1L))
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val file = File(context.getExternalFilesDir(null), "native-attendance.png")
            file.parentFile?.mkdirs()
            assertTrue(UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(file))
            assertTrue(file.isFile && file.length() > 0L)
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("screencap -p /sdcard/Download/native-attendance.png").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
            scenario.onActivity { activity ->
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                (content.getChildAt(0) as android.widget.ScrollView).fullScroll(View.FOCUS_DOWN)
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("screencap -p /sdcard/Download/native-attendance-bottom.png").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
        }
    }

    @Test
    fun attendanceLoginButtonNavigatesOnlyToOfficialLoginActivity() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(LoginActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.findViewById<Button>(AttendanceActivity.ID_LOGIN).performClick()
                }
                assertNotNull(instrumentation.waitForMonitorWithTimeout(monitor, 2_000))
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun historyShowsNativeOfflineStateWithoutFixtureRows() {
        ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertNotNull(activity.findViewById<TextView>(HistoryActivity.ID_TITLE))
                assertNotNull(activity.findViewById<TextView>(HistoryActivity.ID_STATE))
                val state = activity.findViewById<TextView>(HistoryActivity.ID_STATE).text.toString()
                assertTrue(state.contains("Login resmi diperlukan", ignoreCase = true) || state.contains("offline", ignoreCase = true))
                assertTrue(activity.findViewById<android.widget.LinearLayout>(HistoryActivity.ID_ROWS).childCount == 0)
                assertNoWebView(activity.window.decorView)
            }
        }
    }

    @Test fun historyCalendarOpensSelectedNativeDay() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(AttendanceActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.renderHistory(listOf(AttendanceDay("2026-12-10", "PRESENT", "SUBMITTED", "Catatan pengujian emulator")))
                    assertTrue(activity.findViewById<android.widget.LinearLayout>(HistoryActivity.ID_ROWS).childCount == 1)
                    val number = findText(activity.window.decorView, "10") ?: error("Calendar day missing")
                    (number.parent as View).performClick()
                }
                val opened = instrumentation.waitForMonitorWithTimeout(monitor, 3000)
                assertNotNull(opened)
                assertTrue(opened!!.intent.getStringExtra(AttendanceActivity.EXTRA_DATE) == "2026-12-10")
                instrumentation.runOnMainSync { opened.finish() }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    private fun findText(view: View, value: String): TextView? {
        if (view is TextView && view.text.toString() == value) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findText(view.getChildAt(i), value)?.let { return it }
        return null
    }

    private fun assertNoWebView(view: View) {
        assertTrue(view !is WebView)
        if (view is ViewGroup) for (index in 0 until view.childCount) assertNoWebView(view.getChildAt(index))
    }
}

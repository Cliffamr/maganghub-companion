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
import org.junit.Assert.assertEquals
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
                generateSequence(activity.findViewById<View>(AttendanceActivity.ID_ACTIVITY)) { it.parent as? View }
                    .filterIsInstance<android.widget.ScrollView>().single().fullScroll(View.FOCUS_DOWN)
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("screencap -p /sdcard/Download/native-attendance-bottom.png").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
            }
        }
    }

    @Test
    fun officialIsoProfileWithOptionalParticipantStatusAllowsTypingBeforeGps() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val date = "2026-12-10"
        val fixtureText = mapOf(
            AttendanceActivity.ID_ACTIVITY to "fixture emulator: menguji form laporan native dengan mengetik uraian aktivitas secara langsung tanpa login, akses api, atau pengiriman presensi.",
            AttendanceActivity.ID_LESSON to "fixture emulator: mempelajari bahwa periode magang berformat iso tetap mengizinkan pengetikan laporan ketika status peserta tidak tersedia.",
            AttendanceActivity.ID_OBSTACLES to "fixture emulator: lokasi gps belum tersedia, tetapi ketiga kolom laporan harus tetap dapat diisi tanpa membuka akses pengiriman presensi."
        )
        for (participantStatus in listOf("missing", "null")) {
            // Official-shape fixture only; no authenticated account or provider request.
            val profile = JSONObject()
                .put("user_type", "peserta")
                .put("internship_start_date", "2026-12-01T00:00:00.000Z")
                .put("internship_end_date", "2026-12-31T00:00:00.000Z")
                .apply { if (participantStatus == "null") put("participant_status", JSONObject.NULL) }
            val snapshot = AttendanceSnapshot(
                date = date,
                profile = profile,
                attendance = null,
                log = null,
                home = null,
                surveyBlocked = false,
                editable = AttendancePolicy.isEditable(profile, date, date, null, null, false, false),
                blockReason = "",
                sessionVersion = 1L
            )
            assertTrue("ISO period with $participantStatus participant_status must allow editing", snapshot.editable)
            ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity -> activity.renderSnapshot(snapshot) }
                for ((id, text) in fixtureText) {
                    assertTrue("Fixture must satisfy the minimum report length", text.length >= 100)
                    scenario.onActivity { activity ->
                        val field = activity.findViewById<EditText>(id)
                        assertEquals(View.VISIBLE, field.visibility)
                        assertTrue("Field $id must be enabled with $participantStatus participant_status and no GPS", field.isEnabled)
                        assertTrue(field.isFocusableInTouchMode)
                        // Exercise hardware key input without a concurrently composing software IME.
                        field.showSoftInputOnFocus = false
                        activity.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                            .hideSoftInputFromWindow(field.windowToken, 0)
                        assertTrue(field.requestFocus())
                    }
                    instrumentation.waitForIdleSync()
                    // Require each real key to settle with its caret before injecting the next.
                    for ((index, character) in text.withIndex()) {
                        instrumentation.sendStringSync(character.toString())
                        var settled = false
                        val deadline = android.os.SystemClock.uptimeMillis() + 2_000
                        while (!settled && android.os.SystemClock.uptimeMillis() < deadline) {
                            instrumentation.waitForIdleSync()
                            scenario.onActivity { activity ->
                                val field = activity.findViewById<EditText>(id)
                                settled = field.text.toString() == text.take(index + 1) &&
                                    field.selectionStart == index + 1 && field.selectionEnd == index + 1
                            }
                            if (!settled) android.os.SystemClock.sleep(20)
                        }
                        scenario.onActivity { activity ->
                            val field = activity.findViewById<EditText>(id)
                            assertEquals("Injected key $index, cursor ${field.selectionStart}/${field.selectionEnd}",
                                text.take(index + 1), field.text.toString())
                            assertTrue("Injected key $index did not settle at the end", settled)
                        }
                    }
                    instrumentation.waitForIdleSync()
                    scenario.onActivity { activity ->
                        assertEquals(text, activity.findViewById<EditText>(id).text.toString())
                        assertFalse(activity.findViewById<Button>(AttendanceActivity.ID_SUBMIT).isEnabled)
                    }
                }
                scenario.onActivity { activity ->
                    val confirmation = activity.findViewById<CheckBox>(AttendanceActivity.ID_CONFIRM)
                    assertTrue(confirmation.isEnabled)
                    confirmation.isChecked = true
                    assertEquals(0, activity.findViewById<Spinner>(AttendanceActivity.ID_STATUS).selectedItemPosition)
                    val expectedLocation = AttendanceLocationPolicy.heading(
                        context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                        context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED,
                        false, context.getSystemService(android.location.LocationManager::class.java).isProviderEnabled(android.location.LocationManager.GPS_PROVIDER),
                        false, null, android.os.SystemClock.elapsedRealtime()
                    )
                    assertNotNull("Location label must reflect actual permission/provider state", findText(activity.window.decorView, expectedLocation))
                    val input = AttendanceInput(
                        status = "PRESENT",
                        activity = activity.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY).text.toString(),
                        lesson = activity.findViewById<EditText>(AttendanceActivity.ID_LESSON).text.toString(),
                        obstacles = activity.findViewById<EditText>(AttendanceActivity.ID_OBSTACLES).text.toString(),
                        leaveReason = "",
                        confirmed = confirmation.isChecked
                    )
                    assertEquals(
                        listOf("Lokasi perangkat yang valid dan masih baru diperlukan."),
                        AttendancePolicy.errors(snapshot, input, 0L)
                    )
                    assertFalse("Complete, confirmed text without GPS must not enable submission", activity.findViewById<Button>(AttendanceActivity.ID_SUBMIT).isEnabled)
                    assertNoWebView(activity.window.decorView)
                    generateSequence(activity.findViewById<View>(AttendanceActivity.ID_ACTIVITY)) { it.parent as? View }
                        .filterIsInstance<android.widget.ScrollView>().single().fullScroll(View.FOCUS_DOWN)
                }
                if (participantStatus == "null") {
                    instrumentation.waitForIdleSync()
                    val screenshot = "/sdcard/Download/native-attendance-iso-input.png"
                    for (command in listOf("mkdir -p /sdcard/Download", "rm -f $screenshot", "screencap -p $screenshot")) {
                        instrumentation.uiAutomation.executeShellCommand(command).use {
                            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
                        }
                    }
                    val size = instrumentation.uiAutomation.executeShellCommand("stat -c %s $screenshot").use {
                        android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().toString(Charsets.UTF_8).trim().toLongOrNull()
                    }
                    assertTrue("Native input screenshot must be available for CI", size != null && size > 0L)
                }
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
                val login = instrumentation.waitForMonitorWithTimeout(monitor, 8_000)
                assertNotNull("Official LoginActivity must open, including cold WebView startup", login)
                instrumentation.runOnMainSync { login!!.finish() }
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

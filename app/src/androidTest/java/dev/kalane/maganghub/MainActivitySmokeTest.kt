package dev.kalane.maganghub

import android.content.Context
import java.io.File
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivitySmokeTest {
    @Test fun primaryAttendanceActionOpensNativeForm() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SessionVault(context).clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(AttendanceActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val unknown = activity.findViewById<android.widget.TextView>(0x1002)
                    assertEquals("Unknown Home offers verification, not unverified attendance", "Coba Lagi", unknown.text.toString())
                    renderKnownHome(activity, context, false)
                    val action = activity.findViewById<android.widget.TextView>(0x1002)
                    assertEquals("Isi Laporan Hari Ini", action.text.toString())
                    assertTrue(action.performClick())
                }
                val opened = instrumentation.waitForMonitorWithTimeout(monitor, 3000)
                assertNotNull("Primary action must open native attendance, not LoginActivity/WebView", opened)
                instrumentation.runOnMainSync { opened?.finish() }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    @Test fun fixtureHomeRendersOfficialStyleWithoutLiveAccount() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SessionVault(context).clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        val state = AppState(context)
        val elapsed = android.os.SystemClock.elapsedRealtime()
        check(state.recordServerClock("{\"data\":{\"datetime\":\"2026-12-10T08:00:00Z\",\"timezone\":\"Asia/Jakarta\"}}", elapsed, elapsed))
        state.lastHomeJson = "{\"data\":{\"date\":\"2026-12-10\",\"has_attendance\":true,\"is_scheduled_off_day\":false,\"is_holiday\":false}}"
        state.lastHttpStatus = 200
        state.lastCheckedAt = state.serverNow()!!
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                renderKnownHome(activity, context, true)
                assertTrue(activity.findViewById<android.widget.TextView>(0x1001).text.toString().contains("sudah diisi"))
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val screenshot = File(context.getExternalFilesDir(null), "native-home-fixture.png")
            screenshot.parentFile?.mkdirs()
            assertTrue(UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(screenshot))
            saveEvidence("native-home-fixture.png")
        }
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun nativeHomeLaunchesWithoutLoginOrNetwork() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SessionVault(context).clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertNotNull("Native status view must exist", activity.findViewById<android.view.View>(0x1001))
                assertNotNull("Open attendance action must exist", activity.findViewById<android.view.View>(0x1002))
                assertNotNull("Enable reminders switch must exist", activity.findViewById<android.view.View>(0x1003))
            }
            val output = java.io.File(context.getExternalFilesDir(null), "native-home.png")
            assertTrue(UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).takeScreenshot(output))
            saveEvidence("native-home.png")
        }
    }

    private fun renderKnownHome(activity: MainActivity, context: Context, filled: Boolean) {
        val state = AppState(context)
        val elapsed = android.os.SystemClock.elapsedRealtime()
        check(state.recordServerClock("{\"data\":{\"datetime\":\"2026-12-10T08:00:00Z\",\"timezone\":\"Asia/Jakarta\"}}", elapsed, elapsed))
        activity.renderProfile(org.json.JSONObject().put("id", "fixture-home").put("user_type", "peserta")
            .put("name", "Peserta Uji").put("internship_company", "Lingkungan pengujian emulator")
            .put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31")
            .put("participant_status", org.json.JSONObject().put("active_internship", true)))
        activity.renderParticipantHome(ParticipantHome("fixture-home", "2026-12-10", false, true,
            emptyList(), state.sessionVersion, hasAttendance = filled, offDay = false, surveyBlocked = false))
    }

    private fun saveEvidence(name: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("screencap -p /sdcard/Download/$name").use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
        }
    }

    @Test fun nativeRustLibraryEvaluatesUnconfiguredStateSafely() {
        val type = try { Class.forName("dev.kalane.maganghub.RustCore") }
            catch (_: ClassNotFoundException) { fail("Rust JNI bridge is not implemented"); return }
        val instance = type.getField("INSTANCE").get(null)
        val result = org.json.JSONObject(type.getMethod("evaluate", String::class.java).invoke(instance, "{}") as String)
        assertEquals("unknown", result.getString("status"))
        assertFalse(result.getBoolean("remind"))
        assertFalse(result.getBoolean("alarm"))
    }
}

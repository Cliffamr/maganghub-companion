package dev.kalane.maganghub

import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Explicit screenshot matrix only. No session, live transport, location or business mutations. */
@RunWith(AndroidJUnit4::class)
class UiLayoutEvidenceInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val args get() = InstrumentationRegistry.getArguments()

    @Test fun captureNativeLayoutAtRequestedWidthAndFont() {
        assumeTrue(args.getString("ui_matrix") == "true")
        SessionVault(context).clear()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        AutoSubmitStore(context).clear()
        AttendanceDraftStore(context).clear()
        val requested = args.getString("layout_width")!!.toInt()
        val scale = args.getString("layout_font")!!.toFloat()
        val config = context.resources.configuration
        assertTrue("Actual width ${config.screenWidthDp} != $requested", kotlin.math.abs(config.screenWidthDp - requested) <= 2)
        assertEquals("Must exercise actual system font scale", scale, config.fontScale, 0.01f)
        val suffix = "${requested}-${scale.toString().replace('.', '-')}"
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.renderProfile(JSONObject().put("id", "ui-layout-fixture").put("user_type", "peserta")
                        .put("name", "Peserta pengujian tampilan").put("internship_company", "Fixture UI, bukan akun nyata")
                        .put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31"))
                    a.renderParticipantHome(ParticipantHome("ui-layout-fixture", "2026-12-11", false, true, emptyList(),
                        AppState(context).sessionVersion, hasAttendance = false, offDay = false, surveyBlocked = false))
                }
                settle()
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView) }
                capture("ui-home-$suffix")
                scenario.onActivity { a -> a.javaClass.getDeclaredMethod("select", String::class.java).apply { isAccessible = true }.invoke(a, "Akun") }
                settle(); capture("ui-account-$suffix")
            }
            ActivityScenario.launch(AttendanceActivity::class.java).use { scenario ->
                scenario.onActivity { a -> a.renderSnapshot(AttendanceSnapshot("2026-12-11", JSONObject().put("user_type", "peserta"), null, null, null, false, true, "", AppState(context).sessionVersion)) }
                settle()
                scenario.onActivity { a ->
                    assertFalse("No location or review consent: send stays blocked", a.findViewById<View>(AttendanceActivity.ID_SUBMIT).isEnabled)
                    val input = a.findViewById<EditText>(AttendanceActivity.ID_ACTIVITY)
                    assertTrue("Input remains a real native editor", input.isEnabled)
                }
                capture("ui-attendance-$suffix")
            }
            ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
                settle()
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView) }
                capture("ui-templates-$suffix")
            }
            ActivityScenario.launch(DiagnosticsActivity::class.java).use { scenario ->
                settle()
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView) }
                capture("ui-diagnostics-$suffix")
            }
            assertFalse("Layout fixtures must never install a session", SessionVault(context).hasSession())
        } finally {
            AutoSubmitStore(context).clear()
            AttendanceDraftStore(context).clear()
            context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun settle() { instrumentation.waitForIdleSync(); Thread.sleep(150); instrumentation.waitForIdleSync() }
    private fun capture(name: String) {
        for (command in listOf("mkdir -p /sdcard/Download", "screencap -p /sdcard/Download/$name.png")) {
            instrumentation.uiAutomation.executeShellCommand(command).use { ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
        }
        val size = instrumentation.uiAutomation.executeShellCommand("stat -c %s /sdcard/Download/$name.png").use {
            ParcelFileDescriptor.AutoCloseInputStream(it).bufferedReader().readText().trim().toLongOrNull()
        }
        assertTrue("Screenshot missing", size != null && size > 0)
    }

    private fun assertVisibleTextBounds(root: View) {
        val width = root.width
        fun inspect(view: View) {
            if (view.visibility != View.VISIBLE || !view.isShown) return
            if (view is TextView && view !is EditText && view.text.isNotBlank() && view.width > 0) {
                val xy = IntArray(2); view.getLocationOnScreen(xy)
                assertTrue("Text escapes horizontal viewport: ${view.text}", xy[0] >= -1 && xy[0] + view.width <= width + 1)
                val layout = view.layout
                if (layout != null && layout.lineCount > 0 && view.maxLines != 1) {
                    assertTrue("Text clipped vertically: ${view.text}", layout.height <= view.height - view.compoundPaddingTop - view.compoundPaddingBottom + 2)
                }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
        }
        inspect(root)
    }
}

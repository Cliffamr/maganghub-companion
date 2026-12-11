package dev.kalane.maganghub

import android.content.Context
import android.os.ParcelFileDescriptor
import android.graphics.Rect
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
                capture("ui-home-$suffix")
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView) }
                scenario.onActivity { a -> a.javaClass.getDeclaredMethod("select", String::class.java).apply { isAccessible = true }.invoke(a, "Akun") }
                settle(); capture("ui-account-$suffix")
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView) }
            }
            ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    a.renderHistorySnapshot(AttendanceHistorySnapshot(listOf(AttendancePeriod("2026-12-01", "2026-12-31")), 0,
                        JSONObject().put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31"),
                        "2026-12-11", emptyList(), emptySet(), AppState(context).sessionVersion))
                }
                settle(); capture("ui-history-$suffix")
                scenario.onActivity { a ->
                    assertVisibleTextBounds(a.window.decorView)
                    var dates = 0
                    fun inspect(view: View) {
                        if (view.isClickable && view.contentDescription?.toString()?.matches(Regex("2026-12-\\d{2}, (Senin|Selasa|Rabu|Kamis|Jumat|Sabtu|Minggu),.*")) == true) {
                            dates++
                            assertTrue("Calendar target width must remain44dp", view.width >= NativeUi.dp(a, 44))
                            assertTrue("Calendar target height must remain44dp", view.height >= NativeUi.dp(a, 44))
                        }
                        if (view is ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
                    }
                    inspect(a.window.decorView)
                    assertEquals("Every calendar date must be measured", 31, dates)
                }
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
                scenario.onActivity { a ->
                    assertVisibleTextBounds(a.window.decorView)
                    a.findViewById<View>(AttendanceActivity.ID_SUBMIT).requestRectangleOnScreen(Rect(0, 0,
                        a.findViewById<View>(AttendanceActivity.ID_SUBMIT).width, a.findViewById<View>(AttendanceActivity.ID_SUBMIT).height), true)
                }
                settle(); capture("ui-attendance-actions-$suffix")
                if (requested == 360 && scale == 1f) {
                    scenario.onActivity { a ->
                        val field = a.findViewById<EditText>(AttendanceActivity.ID_OBSTACLES)
                        field.requestFocus()
                        a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(field, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        field.post { field.requestRectangleOnScreen(Rect(0, 0, field.width, field.height), true) }
                    }
                    val deadline = android.os.SystemClock.elapsedRealtime() + 5000
                    var keyboard = false
                    while (!keyboard && android.os.SystemClock.elapsedRealtime() < deadline) {
                        settle()
                        scenario.onActivity { a -> keyboard = a.window.decorView.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true }
                        if (!keyboard) Thread.sleep(50)
                    }
                    settle()
                    capture("ui-attendance-ime-$suffix")
                    scenario.onActivity { a ->
                        val field = a.findViewById<EditText>(AttendanceActivity.ID_OBSTACLES)
                        assertTrue("Actual software keyboard must be visible", field.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true)
                        val visible = Rect(); assertTrue("Focused input must remain visible above keyboard", field.getGlobalVisibleRect(visible))
                        val root = a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                        assertTrue("Focused editor must retain typing area: visible=$visible; field=${field.width}x${field.height}; root=${root.width}x${root.height}; padding=${root.paddingTop}/${root.paddingBottom}; scroll=${root.scrollY}; ime=${root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.ime())}", visible.height() >= NativeUi.dp(a, 44))
                        a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
                    }
                }
            }
            ActivityScenario.launch(AutoSubmitActivity::class.java).use { scenario ->
                settle()
                capture("ui-templates-$suffix")
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView) }
                if (requested == 360 && scale == 1f) {
                    lateinit var field: EditText
                    scenario.onActivity { a ->
                        field = AutoSubmitActivity::class.java.getDeclaredField("obstaclesText").apply { isAccessible = true }.get(a) as EditText
                        field.requestFocus()
                        a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(field, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                    }
                    val deadline = android.os.SystemClock.elapsedRealtime() + 5000
                    var keyboard = false
                    while (!keyboard && android.os.SystemClock.elapsedRealtime() < deadline) {
                        settle()
                        scenario.onActivity { keyboard = field.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true }
                        if (!keyboard) Thread.sleep(50)
                    }
                    settle(); capture("ui-templates-ime-$suffix")
                    scenario.onActivity { a ->
                        assertTrue("Actual template software keyboard must be visible", keyboard)
                        val visible = Rect()
                        assertTrue("Template focused editor must remain visible", field.getGlobalVisibleRect(visible))
                        assertTrue("Template editor must retain typing area", visible.height() >= NativeUi.dp(a, 44))
                        a.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
                    }
                }
            }
            ActivityScenario.launch(DiagnosticsActivity::class.java).use { scenario ->
                settle()
                capture("ui-diagnostics-$suffix")
                scenario.onActivity { a -> assertVisibleTextBounds(a.window.decorView); assertCompactHeader(a) }
            }
            ActivityScenario.launch(ParticipantGuideActivity::class.java).use { scenario ->
                settle()
                capture("ui-guide-$suffix")
                scenario.onActivity { a -> assertCompactHeader(a) }
            }
            assertFalse("Layout fixtures must never install a session", SessionVault(context).hasSession())
        } finally {
            AutoSubmitStore(context).clear()
            AttendanceDraftStore(context).clear()
            context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun settle() { instrumentation.waitForIdleSync(); Thread.sleep(150); instrumentation.waitForIdleSync() }
    private fun assertCompactHeader(activity: android.app.Activity) {
        val root = activity.window.decorView
        fun find(view: View): View? {
            if (view.contentDescription?.toString() == "Kembali" && view.isClickable) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            return null
        }
        val back = find(root) ?: throw AssertionError("Accessible back icon missing")
        assertEquals("Back target width", NativeUi.dp(activity, 48), back.width)
        assertEquals("Back target height", NativeUi.dp(activity, 48), back.height)
        val row = back.parent as ViewGroup
        val title = (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<TextView>().single()
        assertTrue("Heading stays beside back", title.left >= back.right && title.right <= row.width)
        assertTrue("Heading wraps without clipping", title.layout.height <= title.height - title.compoundPaddingTop - title.compoundPaddingBottom + 2)
        val box = Rect()
        assertTrue("Back stays in visible header", back.getGlobalVisibleRect(box))
        assertEquals(back.height, box.height())
        assertEquals(android.widget.Button::class.java.name, back.createAccessibilityNodeInfo().className.toString())
    }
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
                    assertTrue("Text clipped vertically: ${view.text}; size=${view.width}x${view.height}/${view.measuredHeight}; textHeight=${layout.height}; parent=${(view.parent as View).height}", layout.height <= view.height - view.compoundPaddingTop - view.compoundPaddingBottom + 2)
                }
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) inspect(view.getChildAt(i))
        }
        inspect(root)
    }
}

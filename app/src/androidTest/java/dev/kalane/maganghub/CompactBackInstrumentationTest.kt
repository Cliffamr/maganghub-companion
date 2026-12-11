package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Local native navigation only: no credentials, provider writes or destructive actions. */
@RunWith(AndroidJUnit4::class)
class CompactBackInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    @Before fun reset() { SessionVault(context).clear() }
    @After fun cleanup() { SessionVault(context).clear() }

    @Test fun participantScreensUseCompactBackBesideHeadingAndClickFinishes() {
        for (name in listOf("CurriculumActivity", "EvaluationActivity", "AllowanceActivity", "SurveyActivity", "ResignationActivity", "ParticipantAnnouncementsActivity", "ParticipantGuideActivity")) {
            ActivityScenario.launch<Activity>(Intent().setClassName(context, "${context.packageName}.$name")).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val back = compactBack(activity)
                    assertTrue("$name must perform its real back action", back.performClick())
                    assertTrue("$name must close, not open another activity", activity.isFinishing)
                }
            }
        }
    }

    @Test fun diagnosisBackKeepsTagAndRealKeyboardAction() {
        ActivityScenario.launch(DiagnosticsActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            lateinit var back: View
            scenario.onActivity { activity ->
                back = compactBack(activity)
                assertSame("Existing diagnostic back target stays addressable", back, activity.window.decorView.findViewWithTag<View>("diagnostics-back"))
                back.isFocusableInTouchMode = true
                assertTrue(back.requestFocus())
            }
            val deadline = android.os.SystemClock.elapsedRealtime() + 5000
            var focused = false
            while (!focused && android.os.SystemClock.elapsedRealtime() < deadline) {
                scenario.onActivity { focused = it.hasWindowFocus() && back.hasFocus() && back.isLaidOut }
                if (!focused) Thread.sleep(25)
            }
            assertTrue("Key injection requires a laid-out focused window", focused)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            val closedBy = android.os.SystemClock.elapsedRealtime() + 5000
            while (scenario.state != androidx.lifecycle.Lifecycle.State.DESTROYED && android.os.SystemClock.elapsedRealtime() < closedBy) {
                instrumentation.waitForIdleSync()
                Thread.sleep(25)
            }
            assertEquals("Enter on native back target closes the screen", androidx.lifecycle.Lifecycle.State.DESTROYED, scenario.state)
        }
    }

    private fun compactBack(activity: Activity): View {
        val all = views(activity.window.decorView)
        assertFalse("Back navigation must not remain a large text button", all.filterIsInstance<Button>().any { it.text.toString() == "Kembali" })
        val back = all.singleOrNull { it.contentDescription?.toString() == "Kembali" && it.isClickable }
        assertNotNull("An icon-only accessible back target is required", back)
        back!!
        val target = NativeUi.dp(activity, 48)
        assertEquals("Compact back width stays48dp", target, back.width)
        assertEquals("Compact back touch height stays48dp", target, back.height)
        assertEquals(Button::class.java.name, back.createAccessibilityNodeInfo().className.toString())
        assertTrue(back.isFocusable)
        assertTrue("Native focus and pressed feedback remain", back.foreground?.isStateful == true)
        val row = back.parent as ViewGroup
        val title = (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<TextView>().singleOrNull()
        assertNotNull("Back belongs beside the page heading", title)
        assertTrue("Heading must be to the right of the icon", title!!.left >= back.right)
        assertFalse("Icon target has no duplicate visible label", views(back).filterIsInstance<TextView>().any { it.text.isNotBlank() })
        return back
    }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}

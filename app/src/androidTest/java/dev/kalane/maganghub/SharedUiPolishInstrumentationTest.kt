package dev.kalane.maganghub

import android.graphics.Color
import android.view.View
import android.view.KeyEvent
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Native presentation fixtures only; never installs credentials or dispatches a report. */
@RunWith(AndroidJUnit4::class)
class SharedUiPolishInstrumentationTest {
    @Test fun secondaryTextOnPageMeetsNormalTextContrast() {
        assertTrue("Secondary page text must meet 4.5:1", contrast(NativeUi.MUTED, NativeUi.PAGE) >= 4.5)
    }

    @Test fun controlBoundaryIsDistinctFromDecorativeDivider() {
        val field = try { NativeUi::class.java.getDeclaredField("CONTROL_BORDER").apply { isAccessible = true } }
        catch (_: NoSuchFieldException) { fail("A separate accessible control boundary token is missing"); return }
        val border = field.getInt(NativeUi)
        assertTrue("Input boundary needs 3:1 against white", contrast(border, NativeUi.SURFACE) >= 3.0)
        assertNotEquals("Do not darken every decorative divider", border, NativeUi.BORDER)
    }

    @Test fun nativeButtonHasVisibleFocusPressedAndDisabledStates() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var clicked = 0
            lateinit var button: Button
            scenario.onActivity { activity ->
                button = NativeUi.button(activity, "Fixture action") { clicked++ }
                activity.setContentView(button)
                assertTrue("Native button must keep its accessible action role", button.createAccessibilityNodeInfo().className == Button::class.java.name)
                assertTrue("A shared foreground must paint focus and pressed feedback", button.foreground?.isStateful == true)
                button.isFocusableInTouchMode = true
                assertTrue(button.requestFocus())
                assertTrue(button.hasFocus())
            }
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val deadline = android.os.SystemClock.elapsedRealtime() + 5000
            var focused = false
            while (!focused && android.os.SystemClock.elapsedRealtime() < deadline) {
                scenario.onActivity { focused = it.hasWindowFocus() && button.hasFocus() && button.isLaidOut }
                if (!focused) Thread.sleep(25)
            }
            assertTrue("Real key injection requires a laid-out, focused app window", focused)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            instrumentation.waitForIdleSync()
            scenario.onActivity {
                assertEquals(1, clicked)
                button.isEnabled = false
                assertFalse(button.isEnabled)
                assertTrue(button.currentTextColor != Color.TRANSPARENT)
                assertTrue(button.textColors.isStateful)
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
            instrumentation.waitForIdleSync()
            assertEquals("Disabled keyboard action must never dispatch", 1, clicked)
        }
    }

    private fun contrast(a: Int, b: Int): Double {
        fun luminance(c: Int): Double {
            fun linear(channel: Int): Double {
                val value = channel / 255.0
                return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * linear(Color.red(c)) + 0.7152 * linear(Color.green(c)) + 0.0722 * linear(Color.blue(c))
        }
        val x = luminance(a); val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }
}

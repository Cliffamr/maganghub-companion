package dev.kalane.maganghub

import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The first-launch guide shows once; "Nanti" records it so a relaunch stays quiet. No permission is granted here. */
@RunWith(AndroidJUnit4::class)
class PermissionOnboardingInstrumentationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @After fun restore() = PermissionOnboarding.markDone(context)

    @Test fun guideShowsOnceThenStaysQuiet() {
        val missing = PermissionOnboarding.missing(Build.VERSION.SDK_INT,
            { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }, ReminderScheduler(context).exactAlarmAllowed())
        assumeTrue("Emulator already grants every permission", missing.isNotEmpty())
        PermissionOnboarding.markDone(context, false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var dialog: AlertDialog? = null
            val deadline = SystemClock.elapsedRealtime() + 5_000
            while (dialog?.isShowing != true && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.waitForIdleSync()
                scenario.onActivity { dialog = it.onboardingDialog }
                if (dialog?.isShowing != true) SystemClock.sleep(100)
            }
            assertTrue("Izin aplikasi dialog must show on first launch", dialog?.isShowing == true)
            instrumentation.runOnMainSync {
                val message = dialog!!.findViewById<TextView>(android.R.id.message).text.toString()
                missing.forEach { assertTrue("Missing item not listed: $it", message.contains(it)) }
                dialog!!.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            }
            instrumentation.waitForIdleSync()
            assertTrue(PermissionOnboarding.done(context))
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertNull("No guide after it was answered", it.onboardingDialog) }
        }
        assertEquals(true, PermissionOnboarding.done(context))
    }
}

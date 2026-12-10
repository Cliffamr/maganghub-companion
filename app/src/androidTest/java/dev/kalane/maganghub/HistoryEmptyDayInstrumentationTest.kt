package dev.kalane.maganghub

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryEmptyDayInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun isolateAccount() {
        SessionVault(context).clear()
        assertFalse(SessionVault(context).hasSession())
    }

    @After
    fun clearAccount() {
        SessionVault(context).clear()
    }

    @Test
    fun calendarEmptyDayOpensNativeAttendanceWithSelectedDate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(AttendanceActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    // Rendering fixture only: no login, API request, or attendance submission.
                    activity.renderHistory(listOf(AttendanceDay("2026-12-10", "PRESENT", "SUBMITTED", "Catatan pengujian emulator")))
                    assertEquals(1, activity.findViewById<LinearLayout>(HistoryActivity.ID_ROWS).childCount)
                    val number = findText(activity.window.decorView, "11") ?: error("Empty calendar day 2026-12-11 missing")
                    (number.parent as View).performClick()
                }
                val opened = instrumentation.waitForMonitorWithTimeout(monitor, 3_000)
                assertNotNull("Empty calendar day 2026-12-11 must launch AttendanceActivity", opened)
                try {
                    assertEquals("2026-12-11", opened!!.intent.getStringExtra(AttendanceActivity.EXTRA_DATE))
                } finally {
                    instrumentation.runOnMainSync { opened!!.finish() }
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun findText(view: View, value: String): TextView? {
        if (view is TextView && view.text.toString() == value) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) findText(view.getChildAt(index), value)?.let { return it }
        return null
    }
}

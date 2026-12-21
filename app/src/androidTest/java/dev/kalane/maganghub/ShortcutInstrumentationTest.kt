package dev.kalane.maganghub

import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Launcher shortcuts route through MainActivity. Targets are intercepted, so nothing loads or sends. */
@RunWith(AndroidJUnit4::class)
class ShortcutInstrumentationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun attendanceShortcutOpensTodayForm() {
        val started = launch("attendance")
        assertEquals(AttendanceActivity::class.java.name, started.component?.className)
        assertNull("No date means today", started.getStringExtra(AttendanceActivity.EXTRA_DATE))
        assertFalse(started.getBooleanExtra(AttendanceActivity.EXTRA_AI, false))
    }

    @Test fun aiShortcutAsksFormToOpenDraftDialog() {
        val started = launch("ai")
        assertEquals(AttendanceActivity::class.java.name, started.component?.className)
        assertTrue(started.getBooleanExtra(AttendanceActivity.EXTRA_AI, false))
    }

    @Test fun historyShortcutOpensHistory() {
        assertEquals(HistoryActivity::class.java.name, launch("history").component?.className)
    }

    private fun launch(target: String): Intent {
        var captured: Intent? = null
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                val name = intent.component?.className
                if (name == AttendanceActivity::class.java.name || name == HistoryActivity::class.java.name) { captured = intent; return Instrumentation.ActivityResult(0, null) }
                return null
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            val intent = Intent(context, MainActivity::class.java).putExtra("shortcut", target)
            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                val deadline = SystemClock.elapsedRealtime() + 3_000L
                while (captured == null && SystemClock.elapsedRealtime() < deadline) { instrumentation.waitForIdleSync(); SystemClock.sleep(50) }
                scenario.onActivity { assertFalse("Shortcut is consumed so a recreate never reopens it", it.intent.hasExtra("shortcut")) }
            }
        } finally { instrumentation.removeMonitor(monitor) }
        return captured ?: throw AssertionError("Shortcut $target opened nothing")
    }
}

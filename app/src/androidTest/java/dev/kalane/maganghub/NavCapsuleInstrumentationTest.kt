package dev.kalane.maganghub

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Local navigation only: no credentials, provider requests or writes. */
@RunWith(AndroidJUnit4::class)
class NavCapsuleInstrumentationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun historyShowsCapsuleAndTapReturnsToChosenTab() = fromHistory("Beranda") { tabs ->
        assertTrue("Riwayat is the selected tab", tabs.getValue("Riwayat").isSelected)
        assertTrue(tabs.getValue("Beranda").performClick())
    }

    @Test fun slidingAlongCapsuleSwitchesTabOnLift() = fromHistory("Perkembangan") { tabs ->
        val from = tabs.getValue("Beranda"); val to = tabs.getValue("Perkembangan")
        val capsule = from.parent as ViewGroup
        val y = from.height / 2f; val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float) = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0).also {
            capsule.dispatchTouchEvent(it); it.recycle()
        }
        send(MotionEvent.ACTION_DOWN, from.left + from.width / 2f)
        send(MotionEvent.ACTION_MOVE, from.left + from.width / 2f + 40f * capsule.resources.displayMetrics.density)
        send(MotionEvent.ACTION_MOVE, to.left + to.width / 2f)
        send(MotionEvent.ACTION_UP, to.left + to.width / 2f)
    }

    @Test fun pressingAnotherTabShowsOneHighlightAndCancelRestoresIt() {
        ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val tabs = views(activity.window.decorView).filter { it.isClickable && it.contentDescription?.toString() in NativeUi.TABS.map { t -> t.first } }
                    .associateBy { it.contentDescription.toString() }
                val capsule = tabs.getValue("Riwayat").parent as ViewGroup
                fun lit() = tabs.filterValues { (it as ViewGroup).getChildAt(0).background != null }.keys
                assertEquals(setOf("Riwayat"), lit())
                tabs.values.forEach { assertFalse("Tabs show no second pressed fill", it.foreground is android.graphics.drawable.RippleDrawable) }
                val target = tabs.getValue("Perkembangan"); val y = target.height / 2f; val start = SystemClock.uptimeMillis()
                fun send(action: Int) = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, target.left + target.width / 2f, y, 0).also {
                    capsule.dispatchTouchEvent(it); it.recycle()
                }
                send(MotionEvent.ACTION_DOWN)
                assertEquals("Only the touched tab is highlighted", setOf("Perkembangan"), lit())
                send(MotionEvent.ACTION_CANCEL)
                assertEquals("Cancel returns the pill to the open tab", setOf("Riwayat"), lit())
            }
        }
    }

    private fun fromHistory(expected: String, act: (Map<String, View>) -> Unit) {
        val monitor = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(HistoryActivity::class.java).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val tabs = views(activity.window.decorView).filter { it.isClickable && it.contentDescription?.toString() in NativeUi.TABS.map { t -> t.first } }
                        .associateBy { it.contentDescription.toString() }
                    assertEquals(4, tabs.size)
                    act(tabs)
                }
                val opened = instrumentation.waitForMonitorWithTimeout(monitor, 3_000)
                assertNotNull("Capsule must return to the home shell", opened)
                try { assertEquals(expected, opened!!.intent.getStringExtra("page")) }
                finally { instrumentation.runOnMainSync { opened!!.finish() } }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}

package dev.kalane.maganghub

import android.content.Context
import android.widget.Switch
import android.view.View
import android.view.ViewGroup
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

/** UI and scheduling contract only; no official session, network or business mutation. */
@RunWith(AndroidJUnit4::class)
class ReviewMonitorIntegrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun isolate() {
        SessionVault(context).clear()
        context.getSharedPreferences("maganghub_review_monitor", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun clear() {
        context.getSharedPreferences("maganghub_review_monitor", Context.MODE_PRIVATE).edit().clear().commit()
        SessionVault(context).clear()
    }

    @Test fun reviewMonitorIsIndependentOfAttendanceReminderAndDoesNotDispatchWithoutSession() {
        context.getSharedPreferences("maganghub_review_monitor", Context.MODE_PRIVATE).edit().putBoolean("enabled", true).commit()
        AppState(context).enabled = false
        val type = try { Class.forName("dev.kalane.maganghub.ReviewMonitorScheduler") }
        catch (missing: ClassNotFoundException) { throw AssertionError("Review monitor scheduler is missing", missing) }
        val scheduler = type.getConstructor(Context::class.java).newInstance(context)
        type.getMethod("cancel").invoke(scheduler)
        type.getMethod("schedule").invoke(scheduler)
        val jobs = androidx.work.WorkManager.getInstance(context).getWorkInfosForUniqueWork("maganghub_review_monitor_periodic").get(5, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue("No session must not enqueue a fresh official-account check", jobs.none { !it.state.isFinished })
    }

    @Test fun explicitMonitorOptInSchedulesWhileAttendanceRemindersAreOffWithoutImmediateDispatch() {
        context.getSharedPreferences("maganghub_review_monitor", Context.MODE_PRIVATE).edit().putBoolean("enabled", true).commit()
        AppState(context).enabled = false
        SessionVault(context).save("fixture-review-schedule-token", "")
        val type = try { Class.forName("dev.kalane.maganghub.ReviewMonitorScheduler") }
        catch (missing: ClassNotFoundException) { throw AssertionError("Review monitor scheduler is missing", missing) }
        val scheduler = type.getConstructor(Context::class.java).newInstance(context)
        try {
            type.getMethod("schedule").invoke(scheduler)
            val jobs = androidx.work.WorkManager.getInstance(context).getWorkInfosForUniqueWork("maganghub_review_monitor_periodic").get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(1, jobs.count { !it.state.isFinished })
            assertTrue(jobs.none { it.state == androidx.work.WorkInfo.State.RUNNING })
            type.getMethod("schedule").invoke(scheduler)
            val again = androidx.work.WorkManager.getInstance(context).getWorkInfosForUniqueWork("maganghub_review_monitor_periodic").get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(1, again.count { !it.state.isFinished })
        } finally { type.getMethod("cancel").invoke(scheduler); SessionVault(context).clear() }
    }

    @Test fun disconnectClearsReviewOptInAndBaselineWithoutDeletingOfficialData() {
        val prefs = context.getSharedPreferences("maganghub_review_monitor", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("enabled", true).commit()
        SessionVault(context).save("fixture-disconnect-review-token", "")
        val storeType = Class.forName("dev.kalane.maganghub.ReviewNotificationStore")
        val store = storeType.getConstructor(Context::class.java).newInstance(context)
        val apply = storeType.getMethod("apply", String::class.java, Long::class.javaPrimitiveType,
            Map::class.java, kotlin.jvm.functions.Function1::class.java)
        apply.invoke(store, "fixture-own-account", AppState(context).sessionVersion, mapOf("report:fixture" to "pending"), { _: String -> true })
        val statePrefs = context.getSharedPreferences("maganghub_review_notification_state", Context.MODE_PRIVATE)
        assertTrue(statePrefs.all.isNotEmpty())
        InstrumentationRegistry.getInstrumentation().runOnMainSync { OfficialApi(context).disconnect() }
        assertFalse(SessionVault(context).hasSession())
        assertFalse(prefs.getBoolean("enabled", false))
        assertTrue(statePrefs.all.isEmpty())
    }

    @Test fun settingsExposeReviewAndAnnouncementNotificationsSeparatelyFromAttendanceReminders() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val method = activity.javaClass.getDeclaredMethod("select", String::class.java)
                method.isAccessible = true
                method.invoke(activity, "Pengingat")
                val views = descendants(activity.window.decorView)
                assertTrue("Review notifications need their own explicit opt-in", views.filterIsInstance<Switch>().any {
                    it.text.toString() == "Notifikasi laporan & pengumuman"
                })
                assertTrue("Periodic monitoring must not be mislabeled realtime push", views.filterIsInstance<TextView>().any {
                    val text = it.text.toString()
                    text.contains("30 menit") && text.contains("bukan push real-time")
                })
                assertFalse(SessionVault(context).hasSession())
            }
        }
    }

    private fun descendants(view: View): List<View> = buildList {
        add(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) addAll(descendants(view.getChildAt(index)))
    }
}

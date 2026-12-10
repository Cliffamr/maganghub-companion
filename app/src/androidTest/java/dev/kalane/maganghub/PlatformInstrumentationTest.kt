package dev.kalane.maganghub

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Data
import androidx.work.WorkManager
import androidx.work.testing.TestWorkerBuilder
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PlatformInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val executor = Executors.newSingleThreadExecutor()

    @Before fun reset() {
        ReminderScheduler(context).cancel()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        SessionVault(context).clear()
        if (Build.VERSION.SDK_INT >= 33) InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }
    @After fun cleanup() { ReminderScheduler(context).cancel(); AppState(context).enabled = false; AppState(context).clearStatus(); SessionVault(context).clear(); executor.shutdownNow() }

    @Test fun sessionVaultEncryptsAtRestAndClearRemovesDecryptedSession() {
        val vault = SessionVault(context)
        vault.save("isolated-test-token", "")
        assertTrue(vault.hasSession())
        assertEquals("isolated-test-token", vault.credentials()?.accessToken)
        val stored = context.getSharedPreferences("maganghub_session_vault", Context.MODE_PRIVATE).all.toString()
        assertFalse(stored.contains("isolated-test-token"))
        vault.clear()
        assertFalse(vault.hasSession())
        assertNull(vault.credentials())
    }

    @Test fun appDefaultsAreOptInAndUnknownDoesNotRemind() {
        val state = AppState(context)
        assertFalse(state.enabled)
        assertTrue(state.alarmEnabled)
        assertEquals("", state.zoneId)
        assertNull(state.serverClock())
        assertEquals("", state.today())
        assertEquals("unknown", state.evaluate().getString("status"))
        assertFalse(state.evaluate().getBoolean("remind"))
    }

    @Test fun sameDayTerminalStatusCancelsEvenOldButYesterdayCannot() {
        val state = AppState(context)
        state.enabled = true
        syncFixtureClock(state)
        state.lastHomeJson = home(state.today(), true)
        state.lastHttpStatus = 200
        state.lastCheckedAt = 1
        assertEquals("complete", state.evaluate().getString("status"))
        assertTrue(state.evaluate().getBoolean("cancel_today"))
        state.lastHomeJson = home(LocalDate.parse(state.today()).minusDays(1).toString(), true)
        assertEquals("unknown", state.evaluate().getString("status"))
    }

    @Test fun workerClearsVisibleReminderAfterConfirmedCompletion() {
        val state = AppState(context)
        state.enabled = true
        syncFixtureClock(state)
        Notifications(context).showReminder()
        await("Reminder notification not posted") { activeIds().contains(2001) }
        state.lastHomeJson = home(state.today(), true)
        state.lastHttpStatus = 200
        state.lastCheckedAt = state.serverNow()!!
        val worker = TestWorkerBuilder<ReminderWorker>(context, executor, Data.EMPTY).build()
        worker.doWork()
        await("Reminder notification not canceled") { !activeIds().contains(2001) }
        assertFalse(activeIds().contains(2002))
    }

    @Test fun ordinaryReminderPostsNotificationWithoutSensitiveFields() {
        Notifications(context).showReminder()
        await("Reminder notification not posted") { activeIds().contains(2001) }
        val notification = context.getSystemService(NotificationManager::class.java).activeNotifications.single { it.id == 2001 }.notification
        assertEquals("attendance_reminder", notification.channelId)
        assertEquals(android.app.Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertFalse(notification.extras.toString().contains("isolated-test-token"))
        assertNotNull(notification.contentIntent)
        Notifications(context).cancelAll()
        await("Reminder notification not canceled") { !activeIds().contains(2001) }
    }

    @Test fun reschedulingKeepsOnePeriodicTaskAndTomorrowRemainsAfterCompletion() {
        val state = AppState(context)
        state.enabled = true
        syncFixtureClock(state)
        val scheduler = ReminderScheduler(context)
        scheduler.reschedule()
        scheduler.reschedule()
        val work = WorkManager.getInstance(context).getWorkInfosForUniqueWork("maganghub_attendance_periodic").get(10, TimeUnit.SECONDS)
        assertEquals(1, work.count { !it.state.isFinished })
        state.lastHomeJson = home(state.today(), true)
        state.lastHttpStatus = 200
        state.lastCheckedAt = state.serverNow()!!
        TestWorkerBuilder<ReminderWorker>(context, executor, Data.EMPTY).build().doWork()
        val after = WorkManager.getInstance(context).getWorkInfosForUniqueWork("maganghub_attendance_periodic").get(10, TimeUnit.SECONDS)
        assertEquals(1, after.count { !it.state.isFinished })
    }

    @Test fun schedulingWithoutExactPermissionDoesNotCrashOrClaimGrant() {
        AppState(context).enabled = true
        if (Build.VERSION.SDK_INT >= 31) {
            val manager = context.getSystemService(AlarmManager::class.java)
            assertEquals(manager.canScheduleExactAlarms(), ReminderScheduler(context).exactAlarmAllowed())
        }
        ReminderScheduler(context).reschedule()
        ReminderScheduler(context).cancel()
    }

    private fun syncFixtureClock(state: AppState) {
        val elapsed = android.os.SystemClock.elapsedRealtime()
        assertTrue(state.recordServerClock("""{"data":{"datetime":"2026-12-10T15:00:00Z","timezone":"Asia/Jakarta"}}""", elapsed, elapsed))
    }
    private fun await(message: String, check: () -> Boolean) {
        val deadline = android.os.SystemClock.elapsedRealtime() + 5000
        while (!check() && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
        assertTrue(message, check())
    }
    private fun activeIds(): Set<Int> = context.getSystemService(NotificationManager::class.java).activeNotifications.map { it.id }.toSet()
    private fun home(date: String, attended: Boolean) = """{"data":{"date":"$date","has_attendance":$attended,"is_scheduled_off_day":false,"is_holiday":false}}"""
}

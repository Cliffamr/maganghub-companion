package dev.kalane.maganghub

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlarmRuntimeInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val state get() = AppState(context)
    private val ui get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    @Before fun setup() {
        ReminderScheduler(context).cancel()
        context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
        // This isolated fixture never invokes the official API or changes attendance.
        SessionVault(context).clear()
        if (Build.VERSION.SDK_INT >= 33) ui.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }
    @After fun cleanup() {
        state.enabled = false
        context.stopService(Intent(context, AlarmService::class.java))
        ReminderScheduler(context).cancel()
        state.clearStatus()
        // Revoking exact-alarm access kills this instrumented process on Android 12+.
        // Keep the test grant until runner uninstall; schedules/service are already canceled above.
    }

    @Test fun foregroundUserTestStartsRealAlarmAndStopActionDoesNotMarkAttendance() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.startForegroundService(Intent(activity, AlarmService::class.java)
                    .setAction(AlarmService.ACTION_TEST_ALARM).putExtra(AlarmService.EXTRA_TEST, true)
                    .putExtra(AlarmService.EXTRA_MESSAGE, "Tes instrumentasi; bukan data akun"))
            }
            await("Foreground alarm notification was not posted") { alarmNotification() != null }
            assertEquals("attendance_alarm", alarmNotification()!!.channelId)
            assertTrue(state.lastAlarmDate.isEmpty())
            context.sendBroadcast(Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_STOP_ALARM))
            await("Stop action failed to dismiss alarm") { alarmNotification() == null }
            assertEquals("", state.lastHomeJson)
            assertEquals("unknown", state.evaluate().getString("status"))
        }
    }

    @Test fun realExactAlarmDispatchesFromBackgroundAndSnoozeStopsSound() {
        if (Build.VERSION.SDK_INT >= 31) shell("appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
        val manager = context.getSystemService(AlarmManager::class.java)
        assertTrue(ReminderScheduler(context).exactAlarmAllowed())
        val elapsed = SystemClock.elapsedRealtime()
        assertTrue(state.recordServerClock("""{"data":{"datetime":"2026-12-10T16:29:00Z","timezone":"Asia/Jakarta"}}""", elapsed, elapsed))
        state.enabled = true
        val day = state.today()
        val broadcast = Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_ALARM)
            .putExtra(ReminderReceiver.EXTRA_DATE, day)
        val pending = PendingIntent.getBroadcast(context, 9001, broadcast, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 1_000, pending)
        try {
            await("Real AlarmManager dispatch did not post a warning", 15_000) { alarmNotification() != null }
            assertEquals(day, state.lastAlarmDate)
            assertEquals("unknown", state.evaluate().getString("status"))
            context.sendBroadcast(Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_SNOOZE))
            await("Snooze failed to stop active alarm") { alarmNotification() == null }
            assertTrue(state.snoozeUntil > state.serverNow()!!)
            assertTrue(state.lastHomeJson.isEmpty())
        } finally { manager.cancel(pending); pending.cancel() }
    }

    private fun alarmNotification() = context.getSystemService(NotificationManager::class.java).activeNotifications.find { it.id == 2002 }?.notification
    private fun shell(command: String) { ui.executeShellCommand(command).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() } }
    private fun await(message: String, timeout: Long = 8_000, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeout
        while (!condition() && SystemClock.elapsedRealtime() < end) Thread.sleep(100)
        assertTrue(message, condition())
    }
}

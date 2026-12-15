package dev.kalane.maganghub

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class ReminderScheduler(context: Context) {
    private val appContext = context.applicationContext
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)
    private val workManager = WorkManager.getInstance(appContext)

    fun reschedule() {
        val state = AppState(appContext)
        if (!state.enabled) {
            workManager.cancelUniqueWork(PERIODIC_WORK)
            cancelAlarm(ALARM_REQUEST)
            cancelAlarm(SNOOZE_REQUEST)
            cancelAlarm(SLOT_REQUEST)
            return
        }
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(30, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        scheduleDailyAlarm(state)
        scheduleSlot()
    }

    /** Arms the next fixed reminder time; needs the synced server clock, re-armed by every periodic check. */
    fun scheduleSlot() {
        val state = AppState(appContext)
        val now = state.serverNow()
        val delay = if (state.enabled && now != null) ReminderSlots.delayToNext(now, state.zone(), state.reminderSlots) else null
        if (delay == null) { cancelAlarm(SLOT_REQUEST); return }
        val intent = Intent(appContext, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_SLOT)
        val pending = PendingIntent.getBroadcast(appContext, SLOT_REQUEST, intent, pendingFlags())
        val trigger = SystemClock.elapsedRealtime() + delay
        try {
            if (exactAlarmAllowed()) alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
            else alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
        }
    }

    fun checkSlot() {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInputData(androidx.work.workDataOf("slot" to true))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        workManager.enqueueUniqueWork(SLOT_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel() {
        workManager.cancelUniqueWork(PERIODIC_WORK)
        workManager.cancelUniqueWork(CHECK_WORK)
        cancelAlarm(ALARM_REQUEST)
        cancelAlarm(SNOOZE_REQUEST)
        cancelAlarm(SLOT_REQUEST)
        Notifications(appContext).cancelAll()
        appContext.stopService(Intent(appContext, AlarmService::class.java))
    }

    fun checkNow() {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInputData(androidx.work.workDataOf("manual" to true))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        workManager.enqueueUniqueWork(CHECK_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    internal fun cancelSnooze() { cancelAlarm(SNOOZE_REQUEST) }

    fun scheduleSnooze() {
        val state = AppState(appContext)
        val now = state.serverNow() ?: return
        val remaining = (state.snoozeUntil - now).coerceAtLeast(1_000L)
        if (!state.enabled) return
        val critical = state.lastAlarmDate == state.today() && state.dismissedDate != state.today()
        val intent = Intent(appContext, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_SNOOZE_FIRE)
            .putExtra(ReminderReceiver.EXTRA_DATE, state.today())
            .putExtra(ReminderReceiver.EXTRA_CRITICAL, critical)
        val pending = PendingIntent.getBroadcast(appContext, SNOOZE_REQUEST, intent, pendingFlags())
        alarmManager.cancel(pending)
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + remaining,
            pending
        )
    }

    fun exactAlarmAllowed(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private fun scheduleDailyAlarm(state: AppState) {
        if (!state.alarmEnabled) { cancelAlarm(ALARM_REQUEST); return }
        val clock = state.serverClock()
        if (clock == null) {
            cancelAlarm(ALARM_REQUEST)
            Notifications(appContext).showStatus("Waktu server akun belum tersinkron; alarm belum dapat dijadwalkan.")
            return
        }
        val delay = clock.getLong("alarm_delay_ms").coerceAtLeast(1_000L)
        val trigger = SystemClock.elapsedRealtime() + delay
        val intent = Intent(appContext, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_ALARM)
            .putExtra(ReminderReceiver.EXTRA_DATE, clock.getString("alarm_date"))
        val pending = PendingIntent.getBroadcast(appContext, ALARM_REQUEST, intent, pendingFlags())
        alarmManager.cancel(pending)
        if (exactAlarmAllowed()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
            } catch (_: SecurityException) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
                Notifications(appContext).showStatus("Alarm 23:29 memakai jadwal inexact karena izin alarm exact belum tersedia.")
            }
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
            Notifications(appContext).showStatus("Alarm 23:29 memakai jadwal inexact karena izin alarm exact belum tersedia.")
        }
    }

    private fun cancelAlarm(requestCode: Int) {
        val action = when (requestCode) {
            ALARM_REQUEST -> ReminderReceiver.ACTION_ALARM
            SLOT_REQUEST -> ReminderReceiver.ACTION_SLOT
            else -> ReminderReceiver.ACTION_SNOOZE_FIRE
        }
        val intent = Intent(appContext, ReminderReceiver::class.java).setAction(action)
        val pending = PendingIntent.getBroadcast(appContext, requestCode, intent, pendingFlags())
        alarmManager.cancel(pending)
        pending.cancel()
    }

    private fun pendingFlags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private companion object {
        const val PERIODIC_WORK = "maganghub_attendance_periodic"
        const val CHECK_WORK = "maganghub_attendance_check_now"
        const val ALARM_REQUEST = 2201
        const val SNOOZE_REQUEST = 2202
        const val SLOT_REQUEST = 2203
        const val SLOT_WORK = "maganghub_attendance_slot"
    }
}

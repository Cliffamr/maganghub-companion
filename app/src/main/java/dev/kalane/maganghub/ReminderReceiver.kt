package dev.kalane.maganghub

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            ACTION_BOOT, ACTION_TIMEZONE, ACTION_TIME_SET, ACTION_PACKAGE_REPLACED, ACTION_EXACT_PERMISSION -> {
                if (AppState(app).enabled) ReminderScheduler(app).reschedule()
                ReviewMonitorScheduler(app).schedule()
                // A restart loses the server clock and every alarm; approved reports need both back.
                DatedReportReminder(app).checkNow(needsNetwork = true)
            }
            ACTION_SNOOZE -> {
                AppState(app).snooze()
                stopAlarm(app)
                Notifications(app).cancelReminderAndAlarm()
                ReminderScheduler(app).scheduleSnooze()
            }
            ACTION_SLOT -> if (AppState(app).enabled) {
                ReminderScheduler(app).checkSlot()
                ReminderScheduler(app).scheduleSlot()
            }
            ACTION_STOP_ALARM -> {
                AppState(app).dismissedDate = AppState(app).today()
                AppState(app).cancelSnooze()
                ReminderScheduler(app).cancelSnooze()
                stopAlarm(app)
                Notifications(app).cancelAlarm()
            }
            ACTION_ALARM, ACTION_SNOOZE_FIRE -> {
                val state = AppState(app)
                if (intent.action == ACTION_ALARM && state.enabled) ReminderScheduler(app).reschedule()
                val result = goAsync()
                val executor = Executors.newSingleThreadExecutor()
                executor.execute {
                    try { handleAlarm(app, intent) } finally { result.finish(); executor.shutdown() }
                }
            }
        }
    }

    private fun handleAlarm(context: Context, intent: Intent) {
        val state = AppState(context)
        val now = state.serverNow() ?: return
        if (!state.enabled) return
        val snooze = intent.action == ACTION_SNOOZE_FIRE
        if (snooze) state.cancelSnooze()
        val evaluation = state.evaluate(now)
        if (evaluation.optBoolean("cancel_today")) { stopAlarm(context); Notifications(context).cancelReminderAndAlarm(); return }
        val today = state.today(now)
        val local = Instant.ofEpochMilli(now).atZone(state.zone())
        val minute = local.hour * 60 + local.minute
        val triggerDate = intent.getStringExtra(EXTRA_DATE) ?: return
        val criticalSnooze = snooze && intent.getBooleanExtra(EXTRA_CRITICAL, false)
        if (snooze && !criticalSnooze) {
            val slotPending = state.reminderSlots.isNotEmpty() && evaluation.optString("status") == "pending"
            if (triggerDate == today && (evaluation.optBoolean("remind") || slotPending)) Notifications(context).showReminder()
            return
        }
        if (!state.alarmEnabled || !AlarmDispatchPolicy.allows(today, triggerDate, minute,
                state.dismissedDate, state.lastAlarmDate, state.snoozeUntil > now, criticalSnooze)) return
        val version = state.sessionVersion
        synchronized(SessionVault.SESSION_LOCK) {
            if (state.sessionVersion != version || !state.enabled) return
            state.lastAlarmDate = today
            val service = Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_START)
            try { ContextCompat.startForegroundService(context, service) }
            catch (_: RuntimeException) { Notifications(context).showAlarmFallback() }
        }
        if (!SessionVault(context).hasSession()) return
        val executor = Executors.newSingleThreadExecutor()
        val future = executor.submit(Callable { OfficialApi(context).check(); state.evaluate() })
        try {
            if (future.get(8, TimeUnit.SECONDS).optBoolean("cancel_today")) {
                stopAlarm(context); Notifications(context).cancelReminderAndAlarm()
            }
        } catch (_: Exception) { /* Alarm text is explicitly unknown; audio is bounded. */ }
        finally { future.cancel(true); executor.shutdownNow() }
    }

    private fun stopAlarm(context: Context) { context.stopService(Intent(context, AlarmService::class.java)) }

    companion object {
        const val ACTION_ALARM = "dev.kalane.maganghub.ALARM"
        const val ACTION_SNOOZE = "dev.kalane.maganghub.SNOOZE"
        const val ACTION_STOP_ALARM = "dev.kalane.maganghub.STOP_ALARM"
        const val ACTION_SNOOZE_FIRE = "dev.kalane.maganghub.SNOOZE_FIRE"
        const val ACTION_SLOT = "dev.kalane.maganghub.REMINDER_SLOT"
        const val EXTRA_DATE = "date"
        const val EXTRA_CRITICAL = "critical"
        private const val ACTION_BOOT = "android.intent.action.BOOT_COMPLETED"
        private const val ACTION_TIMEZONE = "android.intent.action.TIMEZONE_CHANGED"
        private const val ACTION_TIME_SET = "android.intent.action.TIME_SET"
        private const val ACTION_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"
        private const val ACTION_EXACT_PERMISSION = "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
    }
}

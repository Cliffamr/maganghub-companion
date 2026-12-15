package dev.kalane.maganghub

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val state = AppState(app)
        val manual = inputData.getBoolean("manual", false)
        // Fixed-time mode: only the slot alarm's check notifies; the periodic check still syncs and clears.
        val slot = inputData.getBoolean("slot", false)
        val slots = state.reminderSlots.isNotEmpty()
        if (!state.enabled && !manual) return Result.success()
        val version = state.sessionVersion
        val cached = state.evaluate()
        if (!cached.optBoolean("cancel_today") && SessionVault(app).hasSession()) OfficialApi(app).check()
        synchronized(SessionVault.SESSION_LOCK) {
            if (state.sessionVersion != version || isStopped) return Result.success()
            val evaluation = state.evaluate()
            when (evaluation.optString("status")) {
                "complete", "off_day" -> {
                    Notifications(app).cancelReminderAndAlarm()
                    app.stopService(android.content.Intent(app, AlarmService::class.java))
                }
                "pending" -> if (!manual && state.enabled && (if (slots) slot && state.snoozeUntil <= (state.serverNow() ?: 0L)
                    else evaluation.optBoolean("remind"))) Notifications(app).showReminder()
                else -> if (state.enabled && !manual) Notifications(app).showStatus("Status belum dapat diperiksa; buka aplikasi untuk login ulang.")
            }
        }
        if (slots && state.enabled) ReminderScheduler(app).scheduleSlot()
        return Result.success()
    }
}

package dev.kalane.maganghub

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val state = AppState(app)
        val manual = inputData.getBoolean("manual", false)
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
                "pending" -> if (!manual && state.enabled && evaluation.optBoolean("remind")) Notifications(app).showReminder()
                else -> if (state.enabled && !manual) Notifications(app).showStatus("Status belum dapat diperiksa; buka aplikasi untuk login ulang.")
            }
        }
        return Result.success()
    }
}

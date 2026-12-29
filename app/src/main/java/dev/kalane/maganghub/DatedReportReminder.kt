package dev.kalane.maganghub

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Asks once, on the report's own server date, for the approval a prepared report needs. Never approves or sends anything. */
class DatedReportReminder(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("maganghub_dated_report", Context.MODE_PRIVATE)

    /** True while a report for today or later exists; an unknown server date keeps the check alive. */
    fun prepared(): Boolean = try {
        val today = AppState(app).today()
        AutoSubmitStore(app).dated().any { today.isEmpty() || it.date >= today }
    } catch (_: Exception) { false }

    internal fun due(): Boolean = try {
        val store = AutoSubmitStore(app)
        DatedReportPolicy.remindNow(store.dated(), store.scheduled(), AppState(app).serverClock(), AutoSubmitTime(app).get(), lastDate())
    } catch (_: Exception) { false }

    /** Send time of today's prepared report, for the notification text. */
    internal fun todaysSendMinute(): Int {
        val store = AutoSubmitStore(app)
        val fallback = AutoSubmitTime(app).get()
        val today = AppState(app).today()
        return store.dated().firstOrNull { it.date == today }?.let { DatedReportPolicy.sendMinute(it, store.scheduled(), fallback) } ?: fallback
    }

    internal fun lastDate(): String = prefs.getString(KEY_LAST, "").orEmpty()
    internal fun mark(date: String) { prefs.edit().putString(KEY_LAST, date).apply() }
    internal fun forget() { prefs.edit().clear().apply() }

    fun schedule() {
        if (!SessionVault(app).hasSession() || !prepared()) { cancel(); return }
        val request = PeriodicWorkRequestBuilder<DatedReportWorker>(30, TimeUnit.MINUTES)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel() { WorkManager.getInstance(app).cancelUniqueWork(WORK) }

    internal companion object {
        const val WORK = "maganghub_dated_report_periodic"
        const val KEY_LAST = "last_reminded_date"
    }
}

class DatedReportWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val reminder = DatedReportReminder(app)
        if (!SessionVault(app).hasSession() || !reminder.prepared()) { reminder.cancel(); return Result.success() }
        val state = AppState(app)
        val version = state.sessionVersion
        // The cached server clock answers most runs. Ask the server only when it is missing or a reminder is due.
        if (state.serverClock() != null && !reminder.due()) return Result.success()
        OfficialApi(app).check()
        synchronized(SessionVault.SESSION_LOCK) {
            if (isStopped || state.sessionVersion != version || !reminder.due()) return Result.success()
            if (state.evaluate().optString("status") !in setOf("complete", "off_day"))
                Notifications(app).showDatedReport(reminder.todaysSendMinute())
            reminder.mark(state.today())
        }
        return Result.success()
    }
}

package dev.kalane.maganghub

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Looks after reports written for a date. On that server date it sets the send the user already approved, or asks once for the
 * approval that is still missing. It never approves and never sends: [AutoSubmitWorker] repeats every check at the send time.
 */
class DatedReportReminder(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("maganghub_dated_report", Context.MODE_PRIVATE)

    /** True while a report for today or later exists; an unknown server date keeps the check alive. */
    fun prepared(): Boolean = try {
        val today = AppState(app).today()
        AutoSubmitStore(app).dated().any { today.isEmpty() || it.date >= today }
    } catch (_: Exception) { false }

    internal fun due(): DayNotice? = try {
        val store = AutoSubmitStore(app)
        DatedReportPolicy.notice(store.dated(), store.scheduled(), AppState(app).serverClock(), AutoSubmitTime(app).get(), lastDate(),
            AutoSubmitScheduler.backgroundLocationAllowed(app))
    } catch (_: Exception) { null }

    /** Send time of today's prepared report, for the notification text. */
    internal fun todaysSendMinute(): Int {
        val store = AutoSubmitStore(app)
        val fallback = AutoSubmitTime(app).get()
        val today = AppState(app).today()
        return store.dated().firstOrNull { it.date == today }?.let { DatedReportPolicy.sendMinute(it, store.scheduled(), fallback) } ?: fallback
    }

    internal fun lastDate(): String = prefs.getString(KEY_LAST, "").orEmpty()
    /** The user already dealt with this date, so no further notice is needed. */
    internal fun mark(date: String) { prefs.edit().putString(KEY_LAST, date).apply() }
    internal fun forget() { prefs.edit().clear().apply() }

    /**
     * Sets today's send for a report this account approved in advance. [clockRestored] also renews a send that was already set,
     * because the restart that lost the server clock lost its alarm too.
     */
    internal fun armApproved(clockRestored: Boolean = false) = synchronized(SessionVault.SESSION_LOCK) {
        try {
            val store = AutoSubmitStore(app)
            val state = AppState(app)
            val clock = state.serverClock() ?: return
            val plan = store.scheduled()
            if (clockRestored && plan?.state == "ARMED" && plan.date == clock.getString("today")) {
                AutoSubmitScheduler(app).schedule(plan)
                return
            }
            val report = DatedReportPolicy.armable(store.dated(), plan, clock) ?: return
            if (report.approvedBy != SessionVault(app).ownerId() || (report.leaveReason == null && !AutoSubmitScheduler.backgroundLocationAllowed(app))) return
            if (plan?.state == "CLAIMED") {
                val message = "Hasil pengiriman ${DatedReportPolicy.label(plan.date)} belum dapat dipastikan. Periksa riwayat; tidak diulang otomatis."
                store.finish(plan.id, "UNCERTAIN", message)
                Notifications(app).showScheduledResult(false, message)
            }
            val armed = ScheduledReport(UUID.randomUUID().toString(), report.date, report.approvedBy, state.sessionVersion, report.id,
                report.activity, report.lesson, report.obstacles, "ARMED", "", report.sendMinute!!, report.leaveReason)
            store.arm(armed)
            try { AutoSubmitScheduler(app).schedule(armed) }
            catch (_: Exception) { store.interrupt("Jadwal belum dapat dipasang; dicoba lagi otomatis.") }
        } catch (_: Exception) { /* Stays approved; the next check tries again and the screen shows the state. */ }
    }

    fun schedule() {
        if (!SessionVault(app).hasSession() || !prepared()) { cancel(); return }
        armApproved()
        wake()
        val request = PeriodicWorkRequestBuilder<DatedReportWorker>(30, TimeUnit.MINUTES)
            .setInitialDelay(15, TimeUnit.MINUTES).setConstraints(connected()).build()
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Android may hold back the 30 minute check for hours at night, so the next approved send also gets its own wake-up. */
    internal fun wake() {
        val manager = app.getSystemService(AlarmManager::class.java)
        val pending = pending()
        manager.cancel(pending)
        val delay = try { DatedReportPolicy.wakeDelay(AutoSubmitStore(app).dated(), AppState(app).serverClock()) } catch (_: Exception) { null }
        if (delay != null) AutoSubmitScheduler.wakeAfter(manager, delay, pending)
    }

    fun checkNow(needsNetwork: Boolean) {
        val request = OneTimeWorkRequestBuilder<DatedReportWorker>()
        if (needsNetwork) request.setConstraints(connected())
        WorkManager.getInstance(app).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.REPLACE, request.build())
    }

    fun cancel() {
        WorkManager.getInstance(app).cancelUniqueWork(WORK)
        app.getSystemService(AlarmManager::class.java).cancel(pending())
    }

    private fun connected() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(app, REQUEST_PREPARE,
        Intent(app, AutoSubmitReceiver::class.java).setAction(AutoSubmitReceiver.ACTION_PREPARE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    internal companion object {
        const val WORK = "maganghub_dated_report_periodic"
        const val WORK_NOW = "maganghub_dated_report_now"
        const val KEY_LAST = "last_reminded_date"
        private const val REQUEST_PREPARE = 2301
    }
}

class DatedReportWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val reminder = DatedReportReminder(app)
        if (!SessionVault(app).hasSession() || !reminder.prepared()) { reminder.cancel(); return Result.success() }
        val state = AppState(app)
        val version = state.sessionVersion
        val clockLost = state.serverClock() == null
        // The cached server clock answers most runs. Ask the server only when it is missing or a notice is due.
        if (!clockLost) {
            reminder.armApproved()
            reminder.wake()
            if (reminder.due() == null) return Result.success()
        }
        OfficialApi(app).check()
        synchronized(SessionVault.SESSION_LOCK) {
            if (isStopped || state.sessionVersion != version) return Result.success()
            reminder.armApproved(clockRestored = clockLost)
            reminder.wake()
            val notice = reminder.due() ?: return Result.success()
            if (state.evaluate().optString("status") !in setOf("complete", "off_day"))
                Notifications(app).showDatedReport(reminder.todaysSendMinute(), notice)
            reminder.mark(state.today())
        }
        return Result.success()
    }
}

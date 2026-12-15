package dev.kalane.maganghub

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Opt-in polling remains independent of reminder enablement and today's attendance completion. */
class ReviewMonitorWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val scheduler = ReviewMonitorScheduler(app)
        if (isStopped || !scheduler.enabled) return Result.success()
        SessionRenewal.prepare(app)
        val session = synchronized(SessionVault.SESSION_LOCK) {
            if (isStopped || !scheduler.enabled) return Result.success()
            val credentials = SessionVault(app).credentials() ?: return Result.success()
            AppState(app).sessionVersion to credentials
        }
        fun current(): Boolean = !isStopped && scheduler.enabled &&
            SessionVault(app).matches(session.first)
        return try {
            ReviewMonitorGate.run {
                if (current()) {
                    val reviews = ReviewMonitorRepository(app).snapshot()
                    val changes = ReviewChanges.read(app, reviews.sessionVersion)
                    val snapshot = reviews.copy(states = reviews.states + changes.states, notices = reviews.notices + changes.notices)
                    synchronized(SessionVault.SESSION_LOCK) {
                        if (current() && snapshot.sessionVersion == session.first) {
                            val notifications = ReviewNotifications(app)
                            ReviewNotificationStore(app).apply(snapshot.accountId, snapshot.sessionVersion, snapshot.states) { id ->
                                val notice = snapshot.notices[id]
                                notice != null && current() && notifications.show(notice.id, notice.title, notice.body, notice.date)
                            }
                        }
                    }
                }
            }
            Result.success()
        } catch (_: Exception) {
            // Do not store a baseline for an incomplete read or resurrect work after logout/disable.
            synchronized(SessionVault.SESSION_LOCK) { if (current()) Result.retry() else Result.success() }
        }
    }
}

class ReviewMonitorScheduler(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("maganghub_review_monitor", Context.MODE_PRIVATE)
    private val workManager = WorkManager.getInstance(app)

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(value) { synchronized(SessionVault.SESSION_LOCK) {
            check(prefs.edit().putBoolean("enabled", value).commit()) { "Pengaturan notifikasi tidak tersimpan." }
        } }

    fun schedule() = synchronized(SessionVault.SESSION_LOCK) {
        if (!enabled || !SessionVault(app).hasSession()) {
            cancel()
            return@synchronized
        }
        val request = PeriodicWorkRequestBuilder<ReviewMonitorWorker>(30, TimeUnit.MINUTES)
            .setInitialDelay(30, TimeUnit.MINUTES)
            .setConstraints(network()).build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun checkNow() = synchronized(SessionVault.SESSION_LOCK) {
        if (!enabled || !SessionVault(app).hasSession()) return@synchronized
        val request = OneTimeWorkRequestBuilder<ReviewMonitorWorker>().setConstraints(network()).build()
        workManager.enqueueUniqueWork(CHECK_WORK, ExistingWorkPolicy.KEEP, request)
    }

    fun cancel() = synchronized(SessionVault.SESSION_LOCK) {
        workManager.cancelUniqueWork(PERIODIC_WORK)
        workManager.cancelUniqueWork(CHECK_WORK)
        Unit
    }

    private fun network() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private companion object {
        const val PERIODIC_WORK = "maganghub_review_monitor_periodic"
        const val CHECK_WORK = "maganghub_review_monitor_check_now"
    }
}

package dev.kalane.maganghub

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Renews the official token early and warns when it cannot be renewed. Uses only the approved renewal path: no hidden
 * login, no business request, no retry of any send. Runs only while a feature that needs the session is on.
 */
class SessionHealthWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val scheduler = SessionHealthScheduler(app)
        val notifier = SessionHealthNotifier(app)
        if (isStopped) return Result.success()
        if (!SessionVault(app).hasSession() || !scheduler.wanted()) {
            notifier.clear()
            scheduler.cancel()
            return Result.success()
        }
        val renewed = SessionRenewal.prepare(app, SessionHealthPolicy.PROACTIVE_MARGIN_SECONDS)
        if (isStopped) return Result.success()
        val credentials = SessionVault(app).credentials()
        val expired = credentials != null &&
            SessionTokenPolicy.needsRefresh(credentials.accessToken, System.currentTimeMillis() / 1000)
        when (SessionHealthPolicy.verdict(credentials != null, renewed, expired)) {
            SessionHealthPolicy.Verdict.WARN -> notifier.warn(scheduler.armed())
            SessionHealthPolicy.Verdict.HEALTHY -> notifier.clear()
            else -> Unit
        }
        return Result.success()
    }
}

class SessionHealthScheduler(context: Context) {
    private val app = context.applicationContext
    private val workManager = WorkManager.getInstance(app)

    /** A send is set for today, or approved for a later date. */
    fun armed(): Boolean = try {
        val store = AutoSubmitStore(app)
        val today = AppState(app).today()
        store.scheduled()?.state == "ARMED" || store.dated().any { it.approved && it.date >= today }
    } catch (_: Exception) { false }

    fun wanted(): Boolean = SessionHealthPolicy.wanted(AppState(app).enabled, ReviewMonitorScheduler(app).enabled,
        armed() || DatedReportReminder(app).prepared())

    fun schedule() {
        if (!SessionVault(app).hasSession() || !wanted()) {
            cancel()
            return
        }
        val request = PeriodicWorkRequestBuilder<SessionHealthWorker>(30, TimeUnit.MINUTES)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        workManager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel() { workManager.cancelUniqueWork(WORK) }

    private companion object { const val WORK = "maganghub_session_health_periodic" }
}

/** One quiet notification at most every six hours; tapping opens the app, where the user chooses to sign in. */
class SessionHealthNotifier(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val prefs = app.getSharedPreferences("maganghub_session_health", Context.MODE_PRIVATE)

    init {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Status sesi resmi", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
    }

    @SuppressLint("MissingPermission") // Runtime permission, app switch and channel are checked below.
    fun warn(armed: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return false
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(CHANNEL) ?: return false
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        val now = System.currentTimeMillis()
        if (!SessionHealthPolicy.shouldPost(prefs.getLong(KEY_LAST, 0L), now)) return false
        val body = if (armed) "Kirim otomatis terjadwal tidak dapat berjalan tanpa sesi yang valid. Buka aplikasi, masuk ke SIAPKerja, lalu pilih Simpan sesi."
        else "Pengingat dan pemeriksaan status tidak dapat berjalan sampai Anda masuk lagi. Ini bukan tanda bahwa Anda belum presensi."
        // With one-time consent the official page restores the session, so the notification opens it directly.
        val target = if (SessionRestoreConsent(app).granted()) LoginActivity::class.java else MainActivity::class.java
        val intent = Intent(app, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val click = PendingIntent.getActivity(app, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentTitle("Sesi resmi perlu diperbarui")
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(click)
            .setAutoCancel(true)
            .build()
        return try {
            manager.notify(TAG, ID, notification)
            prefs.edit().putLong(KEY_LAST, now).apply()
            true
        } catch (_: SecurityException) { false }
    }

    fun clear() {
        manager.cancel(TAG, ID)
        if (prefs.contains(KEY_LAST)) prefs.edit().remove(KEY_LAST).apply()
    }

    private companion object {
        const val CHANNEL = "session_health"
        const val TAG = "session-health"
        const val ID = 4207
        const val KEY_LAST = "last_warned_at"
    }
}

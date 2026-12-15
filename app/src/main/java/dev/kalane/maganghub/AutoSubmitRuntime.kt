package dev.kalane.maganghub

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** One dated report, never a recurring declaration of attendance. Android delivery is best-effort. */
class AutoSubmitScheduler(context: Context) {
    private val app = context.applicationContext
    fun schedule(report: ScheduledReport) {
        require(report.state == "ARMED") { "Laporan belum diaktifkan untuk hari ini." }
        synchronized(SessionVault.SESSION_LOCK) {
            require(SessionVault(app).hasSession() && AppState(app).sessionVersion == report.sessionVersion &&
                AutoSubmitStore(app).scheduled()?.let { it.id == report.id && it.state == "ARMED" } == true) { "Sesi atau jadwal sudah berubah." }
        }
        require(backgroundLocationAllowed(app)) { "Izin lokasi presisi sepanjang waktu diperlukan untuk kirim otomatis." }
        val delay = AutoSubmitPolicy.delay(AppState(app).serverClock(), report.date, report.sendMinute)
            ?: throw IllegalStateException("Jadwal harus dibuat sebelum ${AutoSubmitPolicy.timeLabel(report.sendMinute)} menurut waktu server hari ini.")
        val request = OneTimeWorkRequestBuilder<AutoSubmitWorker>()
            .setInputData(workDataOf("report_id" to report.id)).setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(app).enqueueUniqueWork(FALLBACK_WORK, ExistingWorkPolicy.REPLACE, request)
        val manager = app.getSystemService(AlarmManager::class.java)
        val pending = pending(report.id)
        val trigger = SystemClock.elapsedRealtime() + delay
        manager.cancel(pending)
        try {
            if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
            else manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
        } catch (_: SecurityException) { manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending) }
    }
    fun cancel() {
        WorkManager.getInstance(app).cancelUniqueWork(FALLBACK_WORK)
        WorkManager.getInstance(app).cancelUniqueWork(DISPATCH_WORK)
        val pending = pending("")
        app.getSystemService(AlarmManager::class.java).cancel(pending)
        pending.cancel()
    }
    private fun pending(id: String): PendingIntent = PendingIntent.getBroadcast(app, 2300,
        Intent(app, AutoSubmitReceiver::class.java).setAction(AutoSubmitReceiver.ACTION_FIRE).putExtra("report_id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    companion object {
        const val FALLBACK_WORK = "maganghub_auto_submit_fallback"
        const val DISPATCH_WORK = "maganghub_auto_submit_dispatch"
        fun backgroundLocationAllowed(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                (Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }
}

class AutoSubmitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val id = intent.getStringExtra("report_id") ?: return
        val request = OneTimeWorkRequestBuilder<AutoSubmitWorker>().setInputData(workDataOf("report_id" to id)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(AutoSubmitScheduler.DISPATCH_WORK, ExistingWorkPolicy.KEEP, request)
    }
    companion object { const val ACTION_FIRE = "dev.kalane.maganghub.AUTO_SUBMIT" }
}

class AutoSubmitWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        val state = AppState(app)
        val store = AutoSubmitStore(app)
        var claimed: ScheduledReport? = null
        try {
            val planned = store.scheduled() ?: return Result.success()
            if (planned.id != inputData.getString("report_id") || planned.state != "ARMED" || isStopped) return Result.success()
            claimed = store.claim(planned.id, state.sessionVersion) ?: return Result.success()
            val report = claimed ?: return Result.success()
            if (state.serverClock() == null) {
                finish(store, report, "FAILED", "Waktu server perlu disinkronkan kembali setelah reboot atau kedaluwarsa; jadwalkan ulang melalui aplikasi.")
                return Result.success()
            }
            val clock = state.serverClock() ?: return Result.success()
            val local = java.time.Instant.ofEpochMilli(clock.getLong("epoch_ms")).atZone(java.time.ZoneId.of(clock.getString("timezone")))
            val localMinute = local.hour * 60 + local.minute
            if (report.date != clock.getString("today") || localMinute !in report.sendMinute..(report.sendMinute + 9)) {
                finish(store, report, "FAILED", "Jadwal sudah di luar tanggal atau jendela ${AutoSubmitPolicy.timeLabel(report.sendMinute)}–${AutoSubmitPolicy.timeLabel(report.sendMinute + 9)} waktu server; kirim manual.")
                return Result.success()
            }
            val repository = AttendanceRepository(app)
            val snapshot = repository.load(report.date)
            if (!AutoSubmitPolicy.permits(report, snapshot, state.serverClock(), state.sessionVersion)) {
                val terminal = snapshot.home?.opt("has_attendance") == true || snapshot.attendance != null || snapshot.log != null
                finish(store, report, if (terminal) "SKIPPED" else "FAILED", if (terminal) "Sudah ada catatan; kirim otomatis dilewati." else "Kirim otomatis dibatalkan: tanggal, sesi atau status belum memenuhi syarat.")
                return Result.success()
            }
            if (!AutoSubmitScheduler.backgroundLocationAllowed(app)) {
                finish(store, report, "FAILED", "Kirim otomatis dibatalkan: izin lokasi latar tidak tersedia. Buka presensi manual.")
                return Result.success()
            }
            val location = freshGps(app) ?: run {
                finish(store, report, "FAILED", "GPS asli belum tersedia; kirim otomatis dibatalkan. Buka presensi manual.")
                return Result.success()
            }
            val input = AttendanceInput("PRESENT", report.activity, report.lesson, report.obstacles, "", true,
                location.latitude, location.longitude, TimeUnit.NANOSECONDS.toMillis(location.elapsedRealtimeNanos))
            val outcome = repository.submitScheduled(snapshot, input) {
                val current = store.scheduled()
                !isStopped && current?.id == report.id && current.state == "CLAIMED" &&
                    AutoSubmitScheduler.backgroundLocationAllowed(app) &&
                    AutoSubmitPolicy.permits(report, snapshot, state.serverClock(), state.sessionVersion)
            }
            finish(store, report, when { outcome.confirmed -> "SENT"; outcome.uncertain -> "UNCERTAIN"; else -> "FAILED" }, outcome.message)
        } catch (_: Exception) {
            claimed?.let { try { finish(store, it, "UNCERTAIN", "Hasil pengiriman belum dapat dipastikan. Periksa riwayat; tidak diulang otomatis.") } catch (_: Exception) { } }
        }
        // No WorkManager retry: a lost response may still represent a committed write.
        return Result.success()
    }
    private fun finish(store: AutoSubmitStore, report: ScheduledReport, status: String, message: String) {
        synchronized(SessionVault.SESSION_LOCK) {
            val current = store.scheduled()
            if (AppState(applicationContext).sessionVersion != report.sessionVersion ||
                current?.id != report.id || current.state != "CLAIMED") return
            store.finish(report.id, status, message)
            Notifications(applicationContext).showScheduledResult(status == "SENT", message)
        }
    }

    private fun freshGps(context: Context): Location? {
        if (isStopped || !AutoSubmitScheduler.backgroundLocationAllowed(context)) return null
        val manager = context.getSystemService(LocationManager::class.java)
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return null
        val future = CompletableFuture<Location?>()
        val cancellation = CancellationSignal()
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) { if (validLocation(location)) future.complete(location) }
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) { future.complete(null) }
            @Deprecated("Legacy API callback") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        return try {
            if (Build.VERSION.SDK_INT >= 30) manager.getCurrentLocation(LocationManager.GPS_PROVIDER, cancellation,
                Executor { it.run() }) { location -> future.complete(location?.takeIf { validLocation(it) }) }
            else manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
            future.get(12, TimeUnit.SECONDS)?.takeUnless { isStopped }
        } catch (_: SecurityException) { null }
        catch (_: Exception) { null }
        finally { cancellation.cancel(); try { manager.removeUpdates(listener) } catch (_: SecurityException) { } }
    }
    private fun validLocation(location: Location): Boolean {
        val mock = if (Build.VERSION.SDK_INT >= 31) location.isMock else @Suppress("DEPRECATION") location.isFromMockProvider
        val age = SystemClock.elapsedRealtime() - TimeUnit.NANOSECONDS.toMillis(location.elapsedRealtimeNanos)
        return !mock && location.hasAccuracy() && location.latitude.isFinite() && location.longitude.isFinite() &&
            location.latitude in -90.0..90.0 && location.longitude in -180.0..180.0 && age in 0L..60_000L
    }
}

package dev.kalane.maganghub

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.CompletableFuture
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
        require(report.leaveReason != null || backgroundLocationAllowed(app)) { "Izin lokasi presisi sepanjang waktu diperlukan untuk kirim otomatis." }
        val delay = AutoSubmitPolicy.startDelay(AppState(app).serverClock(), report.date, report.sendMinute)
            ?: throw IllegalStateException("Jadwal harus dibuat sebelum ${AutoSubmitPolicy.timeLabel(report.sendMinute)} menurut waktu server hari ini.")
        val request = OneTimeWorkRequestBuilder<AutoSubmitWorker>()
            .setInputData(workDataOf("report_id" to report.id)).setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(app).enqueueUniqueWork(FALLBACK_WORK, ExistingWorkPolicy.REPLACE, request)
        val manager = app.getSystemService(AlarmManager::class.java)
        val pending = pending(report.id)
        manager.cancel(pending)
        wakeAfter(manager, delay, pending)
        Notifications(app).cancelDatedReport()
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
        /** Exact when Android allows it, otherwise as close as the system offers. */
        internal fun wakeAfter(manager: AlarmManager, delay: Long, pending: PendingIntent) {
            val trigger = SystemClock.elapsedRealtime() + delay
            try {
                if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
                else manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending)
            } catch (_: SecurityException) { manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, trigger, pending) }
        }
        fun backgroundLocationAllowed(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
                (Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED)
    }
}

class AutoSubmitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_PREPARE) { DatedReportReminder(context).checkNow(needsNetwork = false); return }
        if (intent.action != ACTION_FIRE) return
        val id = intent.getStringExtra("report_id") ?: return
        val request = OneTimeWorkRequestBuilder<AutoSubmitWorker>().setInputData(workDataOf("report_id" to id)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(AutoSubmitScheduler.DISPATCH_WORK, ExistingWorkPolicy.KEEP, request)
    }
    companion object {
        const val ACTION_FIRE = "dev.kalane.maganghub.AUTO_SUBMIT"
        /** An approved report is due soon; only sets its send for today, never sends. */
        const val ACTION_PREPARE = "dev.kalane.maganghub.AUTO_SUBMIT_PREPARE"
    }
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
                // Reports are approved ahead, so the date can turn out to be a holiday.
                val dayOff = snapshot.home?.opt("is_holiday") == true || snapshot.home?.opt("is_scheduled_off_day") == true
                finish(store, report, if (terminal || dayOff) "SKIPPED" else "FAILED", when {
                    terminal -> "Sudah ada catatan; kirim otomatis dilewati."
                    dayOff -> "Hari ini libur; kirim otomatis dilewati."
                    else -> "Kirim otomatis dibatalkan: tanggal, sesi atau status belum memenuhi syarat."
                })
                return Result.success()
            }
            val location = if (report.leaveReason == null) {
                if (!AutoSubmitScheduler.backgroundLocationAllowed(app)) {
                    finish(store, report, "FAILED", "Kirim otomatis dibatalkan: izin lokasi latar tidak tersedia. Buka presensi manual.")
                    return Result.success()
                }
                val now = java.time.Instant.ofEpochMilli(state.serverNow() ?: clock.getLong("epoch_ms")).atZone(java.time.ZoneId.of(clock.getString("timezone")))
                val budget = AutoSubmitPolicy.gpsBudgetMs(now.toLocalTime().toSecondOfDay(), report.sendMinute)
                if (budget == 0L) {
                    finish(store, report, "FAILED", "Jendela ${AutoSubmitPolicy.timeLabel(report.sendMinute)}–${AutoSubmitPolicy.timeLabel(report.sendMinute + 9)} hampir habis sebelum lokasi dicari; kirim manual.")
                    return Result.success()
                }
                // Foreground lifts background location throttling; if Android refuses, continue as before.
                try {
                    val info = if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(PROGRESS_ID, Notifications(app).scheduledProgress(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                        else ForegroundInfo(PROGRESS_ID, Notifications(app).scheduledProgress())
                    setForegroundAsync(info).get(5, TimeUnit.SECONDS)
                } catch (_: Exception) { }
                val found = freshLocation(app, budget)
                found.fix ?: run {
                    finish(store, report, "FAILED", found.reason)
                    return Result.success()
                }
            } else null
            val input = if (location == null) {
                AttendanceInput("ON_LEAVE", "", "", "", requireNotNull(report.leaveReason), true)
            } else AttendanceInput("PRESENT", report.activity, report.lesson, report.obstacles, "", true,
                location.latitude, location.longitude, location.elapsedMs)
            val outcome = repository.submitScheduled(snapshot, input) {
                val current = store.scheduled()
                !isStopped && current?.id == report.id && current.state == "CLAIMED" &&
                    (report.leaveReason != null || AutoSubmitScheduler.backgroundLocationAllowed(app)) &&
                    AutoSubmitPolicy.permits(report, snapshot, state.serverClock(), state.sessionVersion)
            }
            finish(store, report, when { outcome.confirmed -> "SENT"; outcome.uncertain -> "UNCERTAIN"; else -> "FAILED" },
                if (outcome.confirmed && location != null) "${outcome.message} Lokasi dari ${AttendanceLocationPolicy.source(location)}." else outcome.message)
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

    private class LocationResult(val fix: RealFix?, val reason: String)

    /** Real position only: GPS first, Wi-Fi/mobile when GPS has no signal, until [budgetMs] runs out. */
    private fun freshLocation(context: Context, budgetMs: Long): LocationResult {
        val denied = LocationResult(null, "Kirim otomatis dibatalkan: izin lokasi latar tidak tersedia. Buka presensi manual.")
        if (isStopped || !AutoSubmitScheduler.backgroundLocationAllowed(context)) return denied
        val future = CompletableFuture<Pair<RealFix?, LocationMiss?>>()
        val search = LocationSearch(context.getSystemService(LocationManager::class.java), AutoSubmitPolicy.gpsHeadStartMs(budgetMs), budgetMs) { fix, miss ->
            future.complete(fix to miss)
        }
        val (fix, miss) = try {
            search.start()
            future.get(budgetMs + 2_000L, TimeUnit.MILLISECONDS)
        } catch (_: java.util.concurrent.TimeoutException) { null to LocationMiss.NO_FIX }
        catch (_: Exception) { null to LocationMiss.ERROR }
        finally { search.cancel() }
        return when {
            isStopped -> LocationResult(null, "Kirim otomatis dihentikan Android sebelum lokasi didapat; kirim manual.")
            fix != null -> LocationResult(fix, "")
            miss == LocationMiss.DENIED -> denied
            miss == LocationMiss.OFF -> LocationResult(null, "Lokasi HP mati saat jadwal berjalan; kirim otomatis dibatalkan. Nyalakan Lokasi lalu kirim manual.")
            miss == LocationMiss.MOCK -> LocationResult(null, "Lokasi palsu (mock) terdeteksi; kirim otomatis dibatalkan.")
            miss == LocationMiss.NO_FIX -> LocationResult(null, "Lokasi tidak didapat dari GPS, Wi-Fi, atau seluler dalam ${budgetMs / 1000} detik; kirim otomatis dibatalkan. Buka presensi manual.")
            else -> LocationResult(null, "Lokasi asli belum tersedia; kirim otomatis dibatalkan. Buka presensi manual.")
        }
    }
    private companion object { const val PROGRESS_ID = 2006 } // next free notification ID after ReviewNotifications 2005
}

package dev.kalane.maganghub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class Notifications(context: Context) {
    private val appContext = context.applicationContext
    private val manager = NotificationManagerCompat.from(appContext)

    init { createChannels() }

    fun showReminder() {
        val notification = NotificationCompat.Builder(appContext, CHANNEL_REMINDER)
            .setSmallIcon(R.drawable.ic_notification)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentTitle("Pengingat MagangHub")
            .setContentText("Buka aplikasi untuk memeriksa status magang.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Buka aplikasi untuk memeriksa status magang di situs resmi."))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openMainIntent())
            .addAction(android.R.drawable.ic_lock_idle_alarm, "Tunda 10 menit", broadcastIntent(ReminderReceiver.ACTION_SNOOZE))
            .addAction(android.R.drawable.ic_menu_edit, "Isi sekarang", openMainIntent("attendance"))
            .build()
        notifySafely(ID_REMINDER, notification)
    }

    fun showStatus(message: String) {
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastAt = prefs.getLong(KEY_STATUS_AT, 0L)
        val messageHash = message.hashCode()
        val lastMessageHash = prefs.getInt(KEY_STATUS_MESSAGE_HASH, 0)
        if (now - lastAt < STATUS_THROTTLE_MS && lastMessageHash == messageHash) return
        prefs.edit().putLong(KEY_STATUS_AT, now).putInt(KEY_STATUS_MESSAGE_HASH, messageHash).apply()
        val notification = NotificationCompat.Builder(appContext, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentTitle("MagangHub Companion")
            .setContentText("Status tidak dapat diverifikasi; buka aplikasi.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Status tidak dapat diverifikasi. Buka aplikasi untuk melihat detail."))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openMainIntent())
            .build()
        notifySafely(ID_STATUS, notification)
    }

    /** [reason] is the stored outcome message, so a cancelled send says why without opening the app. */
    /** Ongoing, silent; shown only while the scheduled send looks for the location in the foreground. */
    fun scheduledProgress(): Notification = NotificationCompat.Builder(appContext, CHANNEL_STATUS)
        .setSmallIcon(R.drawable.ic_notification).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setContentTitle("Mengirim laporan terjadwal").setContentText("Mencari lokasi asli HP…")
        .setOngoing(true).setSilent(true).setPriority(NotificationCompat.PRIORITY_LOW).build()

    fun showScheduledResult(success: Boolean, reason: String = "") {
        val text = if (success) "Laporan terkonfirmasi di server. Buka aplikasi untuk detail." else
            reason.trim().take(300).ifEmpty { "Buka aplikasi dan periksa riwayat; jangan mengirim ulang tanpa pemeriksaan." }
        val notification = NotificationCompat.Builder(appContext, CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_notification).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentTitle(if (success) "Laporan terjadwal terverifikasi" else "Periksa laporan terjadwal")
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openMainIntent()).setAutoCancel(true).build()
        notifySafely(2004, notification)
    }

    /** Today's report needs approval, will be sent, or cannot be sent yet; carries no report text. */
    internal fun showDatedReport(sendMinute: Int, notice: DayNotice) {
        val time = AutoSubmitPolicy.timeLabel(sendMinute)
        val (title, text) = when (notice) {
            DayNotice.APPROVE -> "Laporan hari ini menunggu persetujuan" to "Tinjau dan setujui sebelum pukul $time agar terkirim otomatis. Tanpa persetujuan, laporan tidak dikirim."
            DayNotice.SCHEDULED -> "Laporan hari ini dikirim pukul $time" to "Tidak masuk, izin, atau kegiatannya berbeda? Ketuk untuk membatalkan atau mengubahnya sebelum pukul $time."
            DayNotice.BLOCKED -> "Laporan hari ini belum bisa dikirim" to "Lokasi belum diizinkan sepanjang waktu. Ketuk untuk mengizinkannya sebelum pukul $time, atau isi presensi sendiri."
        }
        notifySafely(ID_DATED, NotificationCompat.Builder(appContext, CHANNEL_REMINDER)
            .setSmallIcon(R.drawable.ic_notification).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentTitle(title)
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT).setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openMainIntent("dated", REQUEST_DATED)).setAutoCancel(true).build())
    }

    internal fun cancelDatedReport() { manager.cancel(ID_DATED) }

    fun updateAvailable(version: String, prerelease: Boolean) {
        val text = "Versi $version${if (prerelease) " (uji)" else ""} siap diunduh. Ketuk untuk memeriksa dan memasang."
        notifySafely(ID_UPDATE, NotificationCompat.Builder(appContext, CHANNEL_UPDATE)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("Pembaruan aplikasi tersedia")
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openMainIntent("update", REQUEST_UPDATE)).setAutoCancel(true).build())
    }

    fun updateResult(message: String) {
        notifySafely(ID_UPDATE, NotificationCompat.Builder(appContext, CHANNEL_UPDATE)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("Pembaruan belum terpasang")
            .setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openMainIntent()).setAutoCancel(true).build())
    }

    fun cancelAll() {
        manager.cancel(ID_REMINDER)
        manager.cancel(ID_ALARM)
        manager.cancel(ID_STATUS)
        manager.cancel(2004)
        manager.cancel(ID_DATED)
    }

    internal fun cancelReminderAndAlarm() {
        manager.cancel(ID_REMINDER)
        manager.cancel(ID_ALARM)
    }

    internal fun cancelAlarm() { manager.cancel(ID_ALARM) }

    internal fun showAlarmFallback() {
        val notification = alarmBuilder()
            .setContentText("Tidak dapat memverifikasi kehadiran. Buka MagangHub resmi sekarang.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Peringatan keselamatan: status kehadiran belum dapat diverifikasi. Ini bukan pernyataan bahwa Anda tidak hadir."))
            .setAutoCancel(true)
            .build()
        notifySafely(ID_ALARM, notification)
    }

    internal fun buildAlarmNotification(testMessage: String? = null): Notification = alarmBuilder()
        .setContentText(testMessage ?: "Status kehadiran belum dapat diverifikasi.")
        .setStyle(NotificationCompat.BigTextStyle().bigText(testMessage ?: "Peringatan: status kehadiran belum dapat diverifikasi. Ini bukan pernyataan bahwa Anda tidak hadir."))
        .setOngoing(true)
        .setAutoCancel(false)
        .setTimeoutAfter(60_000L)
        .build()

    private fun alarmBuilder(): NotificationCompat.Builder = NotificationCompat.Builder(appContext, CHANNEL_ALARM)
        .setSmallIcon(R.drawable.ic_notification)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setContentTitle("Peringatan MagangHub")
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setOnlyAlertOnce(false)
        .setContentIntent(openMainIntent())
        .addAction(android.R.drawable.ic_media_pause, "Berhenti", broadcastIntent(ReminderReceiver.ACTION_STOP_ALARM))
        .addAction(android.R.drawable.ic_lock_idle_alarm, "Tunda 10 menit", broadcastIntent(ReminderReceiver.ACTION_SNOOZE))

    private fun notifySafely(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(
                appContext, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        try { manager.notify(id, notification) } catch (_: SecurityException) { }
    }

    /** Each shortcut needs its own request code: FLAG_UPDATE_CURRENT would rewrite another notification's extras. */
    private fun openMainIntent(shortcut: String? = null, request: Int = if (shortcut == null) REQUEST_MAIN else REQUEST_FILL): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        shortcut?.let { intent.putExtra("shortcut", it) }
        return PendingIntent.getActivity(appContext, request, intent, pendingFlags())
    }

    private fun broadcastIntent(action: String): PendingIntent {
        val intent = Intent(appContext, ReminderReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(appContext, action.hashCode(), intent, pendingFlags())
    }

    private fun pendingFlags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val notificationManager = appContext.getSystemService(NotificationManager::class.java)
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDER, "Pengingat kehadiran", NotificationManager.IMPORTANCE_DEFAULT)
        )
        NotificationChannel(CHANNEL_ALARM, "Peringatan kehadiran", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(alarmSound, attrs)
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 500L, 500L)
            notificationManager.createNotificationChannel(this)
        }
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, "Status koneksi", NotificationManager.IMPORTANCE_LOW)
        )
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULT, "Hasil laporan terjadwal", NotificationManager.IMPORTANCE_HIGH)
        )
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATE, "Pembaruan aplikasi", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private companion object {
        const val CHANNEL_REMINDER = "attendance_reminder"
        const val CHANNEL_ALARM = "attendance_alarm"
        const val CHANNEL_STATUS = "connection_status"
        const val CHANNEL_RESULT = "scheduled_report_results"
        const val CHANNEL_UPDATE = "app_updates"
        const val PREFS = "maganghub_notification_state"
        const val KEY_STATUS_AT = "status_at"
        const val KEY_STATUS_MESSAGE_HASH = "status_message_hash"
        const val STATUS_THROTTLE_MS = 6 * 60 * 60 * 1000L
        const val ID_REMINDER = 2001
        const val ID_ALARM = 2002
        const val ID_STATUS = 2003
        const val REQUEST_MAIN = 2100
        const val REQUEST_FILL = 2101
        const val REQUEST_UPDATE = 2102
        const val REQUEST_DATED = 2103
        const val ID_UPDATE = 2007 // after AutoSubmitRuntime progress 2006
        const val ID_DATED = 2008
    }
}

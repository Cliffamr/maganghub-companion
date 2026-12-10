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
import android.text.Html
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Presentation only: no session, network, content persistence or delivery bookkeeping. */
class ReviewNotifications(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(NotificationChannel(
            CHANNEL, "Ulasan laporan dan pengumuman", NotificationManager.IMPORTANCE_HIGH
        ).apply { lockscreenVisibility = Notification.VISIBILITY_PRIVATE })
    }

    @SuppressLint("MissingPermission") // Runtime permission, app switch and channel are checked below.
    fun show(id: String, title: String, body: String, date: String?): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) return false
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(CHANNEL) ?: return false
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        if (Build.VERSION.SDK_INT >= 28 && channel.group?.let {
                manager.getNotificationChannelGroup(it)?.isBlocked
            } == true) return false

        val reportDate = strictDate(date)
        val generation = AppState(app).sessionVersion
        val intent = Intent(app, if (reportDate != null) AttendanceActivity::class.java else MainActivity::class.java)
            .setAction("${app.packageName}.REVIEW.${hash("$generation:${id.length}:$id:${date.orEmpty()}")}")
            .putExtra("review_session_version", generation)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (reportDate != null) intent.putExtra(AttendanceActivity.EXTRA_DATE, reportDate)
        // Action participates in PendingIntent identity; extras and String.hashCode do not.
        val click = PendingIntent.getActivity(app, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val safeBody = plainText(body, 4_000)
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentTitle(plainText(title, 160))
            .setContentText(safeBody)
            .setStyle(Notification.BigTextStyle().bigText(safeBody))
            .setContentIntent(click)
            .setAutoCancel(true)
            .build()
        return try {
            manager.notify("review:${hash(id)}", NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false // Store must retain the last successfully delivered status for retry.
        }
    }

    fun cancelAll() {
        manager.activeNotifications.filter { it.notification.channelId == CHANNEL }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    private fun strictDate(value: String?): String? {
        if (value == null || !ISO_DATE.matches(value)) return null
        return try { LocalDate.parse(value); value }
        catch (_: DateTimeParseException) { null }
    }

    private fun plainText(value: String, limit: Int): String =
        Html.fromHtml(value.take(32_768), Html.FROM_HTML_MODE_LEGACY).toString()
            .replace(Regex("<[^<>]*>"), "")
            .replace(Regex("[\\p{Cc}\\p{Cf}<>\\s]+"), " ")
            .trim().take(limit)

    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private companion object {
        const val CHANNEL = "review_updates"
        const val NOTIFICATION_ID = 2005
        val ISO_DATE = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
    }
}

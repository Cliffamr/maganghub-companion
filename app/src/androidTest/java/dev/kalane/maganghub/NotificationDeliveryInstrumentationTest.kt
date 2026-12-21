package dev.kalane.maganghub

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationDeliveryInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val ids = setOf(2001, 2002, 2004)
    private lateinit var notifications: Notifications

    @Before fun setup() {
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName, Manifest.permission.POST_NOTIFICATIONS
            )
            assertEquals(PackageManager.PERMISSION_GRANTED,
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS))
        }
        notifications = Notifications(context)
        assertTrue("App notifications must be enabled for delivery tests", manager.areNotificationsEnabled())
        clearNotifications()
    }

    @After fun cleanup() {
        clearNotifications()
        // Keep POST_NOTIFICATIONS granted; revocation can kill the instrumented process.
    }

    @Test fun scheduledSuccessPostsPrivateNotificationOnHighImportanceChannel() {
        notifications.showScheduledResult(true)
        assertDelivered(2004, NotificationManager.IMPORTANCE_HIGH)
    }

    @Test fun scheduledFailurePostsPrivateNotificationOnHighImportanceChannel() {
        notifications.showScheduledResult(false)
        assertDelivered(2004, NotificationManager.IMPORTANCE_HIGH)
    }

    @Test fun scheduledFailureShowsTheStoredReason() {
        notifications.showScheduledResult(false, "GPS asli belum tersedia; kirim otomatis dibatalkan. Buka presensi manual.")
        assertEquals("GPS asli belum tersedia; kirim otomatis dibatalkan. Buka presensi manual.",
            awaitNotification(2004).extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test fun reminderPostsPrivateNotificationOnEnabledChannel() {
        notifications.showReminder()
        assertDelivered(2001, NotificationManager.IMPORTANCE_MIN)
        assertEquals(listOf("Tunda 10 menit", "Isi sekarang"), awaitNotification(2001).actions.map { it.title.toString() })
    }

    @Test fun alarmFallbackPostsPrivateNotificationWithoutStartingService() {
        notifications.showAlarmFallback()
        assertDelivered(2002, NotificationManager.IMPORTANCE_HIGH)
    }

    private fun assertDelivered(id: Int, minimumImportance: Int) {
        val notification = awaitNotification(id)
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull("Notification $id must open the app", notification.contentIntent)
        val channel = manager.getNotificationChannel(notification.channelId)
            ?: throw AssertionError("Notification $id has no registered channel: ${notification.channelId}")
        // Inspect the OS channel, not builder priority. HIGH permits, never guarantees, a banner.
        assertTrue("Notification $id channel ${channel.id} importance ${channel.importance}; expected >= $minimumImportance",
            channel.importance >= minimumImportance)
    }

    private fun awaitNotification(id: Int): Notification {
        val deadline = SystemClock.elapsedRealtime() + 5_000L
        while (true) {
            manager.activeNotifications.firstOrNull { it.id == id }?.let { return it.notification }
            if (SystemClock.elapsedRealtime() >= deadline) {
                throw AssertionError("Notification $id not posted within 5s; active IDs: ${manager.activeNotifications.map { it.id }}")
            }
            SystemClock.sleep(50)
        }
    }

    private fun clearNotifications() {
        ids.forEach { manager.cancel(it) }
        val deadline = SystemClock.elapsedRealtime() + 5_000L
        while (manager.activeNotifications.any { it.id in ids } && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(50)
        }
        assertTrue("Delivery-test notifications were not canceled within 5s",
            manager.activeNotifications.none { it.id in ids })
    }
}

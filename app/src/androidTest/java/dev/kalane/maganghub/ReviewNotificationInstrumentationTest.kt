package dev.kalane.maganghub

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Actual system notifications and PendingIntent delivery; no login, API fixtures or live push. */
@RunWith(AndroidJUnit4::class)
class ReviewNotificationInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val channel = "review_updates"
    private var isolated = false

    @Before fun isolatedEmulatorWithNotificationPermission() {
        // Refuse a live account rather than deleting its credentials or issuing authenticated requests.
        assertFalse("Use a fresh emulator without an API session", SessionVault(context).hasSession())
        isolated = true
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
            assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS))
        }
        clearReviewNotifications()
    }

    @After fun cleanup() { if (isolated) clearReviewNotifications() }

    private fun renderer(): Any {
        val type = try { Class.forName("dev.kalane.maganghub.ReviewNotifications") }
        catch (missing: ClassNotFoundException) {
            throw AssertionError("ReviewNotifications is not implemented", missing)
        }
        return type.getConstructor(Context::class.java).newInstance(context)
    }

    private fun show(target: Any, id: String, title: String, body: String, date: String?) {
        val delivered = target.javaClass.getMethod("show", String::class.java, String::class.java, String::class.java, String::class.java)
            .invoke(target, id, title, body, date)
        assertEquals("Granted notification delivery must report success for $id", true, delivered)
    }

    @Test fun reviewsAndOfficialAnnouncementsAppearOnHighPrivateChannelWithoutHtml() {
        val target = renderer()
        for ((index, label) in listOf("Laporan disetujui", "Laporan perlu revisi", "Laporan ditolak", "Pengumuman resmi").withIndex()) {
            show(target, "fixture-review:kind:$index", "<b>$label</b>", "<p>Periksa <strong>laporan</strong> resmi.</p>", null)
            val posted = awaitNotification(label).notification
            assertEquals(channel, posted.channelId)
            assertEquals(Notification.VISIBILITY_PRIVATE, posted.visibility)
            assertTrue("Click should dismiss the visible notification", posted.flags and Notification.FLAG_AUTO_CANCEL != 0)
            assertNotNull("Native notification needs a click action", posted.contentIntent)
            assertEquals(context.packageName, posted.contentIntent.creatorPackage)
            val title = posted.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val body = posted.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            assertEquals(label, title.trim())
            assertTrue("Body must retain the official plain text", body.contains("Periksa") && body.contains("laporan"))
            for (text in listOf(title, body, posted.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty())) {
                assertFalse("Raw HTML must not appear in Android notifications: $text", Regex("<[^>]+>").containsMatchIn(text))
            }
        }
        val actualChannel = manager.getNotificationChannel(channel)
        assertNotNull("review_updates must be a real NotificationManager channel", actualChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, actualChannel!!.importance)
        assertEquals("Active reviews: ${manager.activeNotifications.filter { it.notification.channelId == channel }.map { Triple(it.tag, it.notification.flags, it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)) }}", 4, activeReviews().size)
        assertFalse(SessionVault(context).hasSession())
    }

    @Test fun differentIdsDoNotOverwriteEvenWhenTheirStringHashesCollideAndSameIdIsStable() {
        val target = renderer()
        val firstId = "fixture-review:Aa"
        val secondId = "fixture-review:BB"
        assertEquals("Fixture must detect a hashCode-only notification identity", firstId.hashCode(), secondId.hashCode())
        show(target, firstId, "Fixture first", "Approved", null)
        val firstKey = identity(awaitNotification("Fixture first"))
        show(target, secondId, "Fixture second", "Revision", null)
        awaitNotification("Fixture second")
        assertEquals("Different official IDs must remain visible together", 2, activeReviews().size)
        assertNotEquals(firstKey, identity(awaitNotification("Fixture second")))
        assertEquals(firstKey, identity(awaitNotification("Fixture first")))

        // Renderer updates identity; cross-poll deduplication belongs to the parent's store.
        show(renderer(), firstId, "Fixture first updated", "Rejected", null)
        assertEquals(firstKey, identity(awaitNotification("Fixture first updated")))
        assertEquals("Active reviews: ${activeReviews().map { Triple(it.tag, it.notification.flags, it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)) }}", 2, activeReviews().size)
        assertEquals(1, activeReviews().count { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == "Fixture second" })
    }

    @Test fun reportClickFromAnOlderSessionCannotOpenAnotherAccountsDetail() {
        val target = renderer()
        show(target, "fixture-session:old", "Old account report", "Approved", "2026-12-10")
        val posted = awaitNotification("Old account report").notification
        AppState(context).sessionVersion = AppState(context).sessionVersion + 1L
        ActivityScenario.launch(MainActivity::class.java).use {
            val monitor = instrumentation.addMonitor(AttendanceActivity::class.java.name, null, false)
            try {
                posted.contentIntent.send()
                val opened = instrumentation.waitForMonitorWithTimeout(monitor, 5000)
                assertNotNull(opened)
                instrumentation.waitForIdleSync()
                assertTrue("A stale notification must finish before loading any other account's report", opened!!.isFinishing || opened.isDestroyed)
            } finally { instrumentation.removeMonitor(monitor) }
        }
    }

    @Test fun distinctReportPendingIntentsKeepTheirExactDatesIncludingALeapDay() {
        val target = renderer()
        show(target, "fixture-report:first", "Fixture report first", "Approved", "2026-12-10")
        val first = awaitNotification("Fixture report first").notification
        show(target, "fixture-report:second", "Fixture report second", "Revision", "2028-02-29")
        val second = awaitNotification("Fixture report second").notification
        assertNotEquals("A shared PendingIntent would overwrite an earlier report date", first.contentIntent, second.contentIntent)
        assertClickRoute(first, AttendanceActivity::class.java, "2026-12-10")
        assertClickRoute(second, AttendanceActivity::class.java, "2028-02-29")
    }

    @Test fun missingOrNonStrictDateOpensMainWithoutAnAttendanceDateOrExternalUri() {
        val target = renderer()
        for ((index, date) in listOf(null, "", "2026-02-30", "2026-2-3", "2026-12-10junk", "2026-12-10T00:00:00Z", " 2026-12-10", "https://example.invalid/report").withIndex()) {
            val title = "Fixture safe route $index"
            show(target, "fixture-announcement:$index", title, "Official announcement", date)
            assertClickRoute(awaitNotification(title).notification, MainActivity::class.java, null)
        }
    }

    private fun assertClickRoute(notification: Notification, expected: Class<out Activity>, date: String?) {
        // Keep a different native activity foreground so Android background-launch policy is not the test subject.
        val host = if (expected == AttendanceActivity::class.java) MainActivity::class.java else AttendanceActivity::class.java
        ActivityScenario.launch(host).use {
            instrumentation.waitForIdleSync()
            val attendance = instrumentation.addMonitor(AttendanceActivity::class.java.name, null, false)
            val main = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
            try {
                assertNotNull(notification.contentIntent)
                notification.contentIntent.send()
                val selected = if (expected == AttendanceActivity::class.java) attendance else main
                val opened = instrumentation.waitForMonitorWithTimeout(selected, 5000)
                assertNotNull("Notification must open ${expected.simpleName}", opened)
                instrumentation.runOnMainSync {
                    assertEquals(expected, opened!!.javaClass)
                    assertEquals(context.packageName, opened.intent.component?.packageName)
                    assertEquals(expected.name, opened.intent.component?.className)
                    assertNull("Notification must never route to an untrusted URI", opened.intent.data)
                    assertEquals(date, opened.intent.getStringExtra(AttendanceActivity.EXTRA_DATE))
                    if (date == null) assertFalse(opened.intent.hasExtra(AttendanceActivity.EXTRA_DATE))
                }
                assertEquals("Notification must not open the other screen", 0, (if (selected === attendance) main else attendance).hits)
                assertFalse("Click must not create an API session", SessionVault(context).hasSession())
            } finally {
                instrumentation.runOnMainSync {
                    listOfNotNull(attendance.lastActivity, main.lastActivity).distinct().forEach { activity -> activity.finish() }
                }
                instrumentation.removeMonitor(attendance)
                instrumentation.removeMonitor(main)
                instrumentation.waitForIdleSync()
            }
        }
    }

    private fun identity(posted: StatusBarNotification): Pair<String?, Int> = posted.tag to posted.id
    private fun activeReviews(): List<StatusBarNotification> = manager.activeNotifications.filter {
        it.notification.channelId == channel && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
    }

    private fun awaitNotification(title: String): StatusBarNotification {
        val deadline = SystemClock.elapsedRealtime() + 5000
        do {
            val matching = activeReviews().filter { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() == title }
            assertTrue("One ID must not post duplicate visible notifications for $title", matching.size <= 1)
            if (matching.size == 1) return matching.single()
            Thread.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("NotificationManager did not post $title on $channel")
    }

    private fun clearReviewNotifications() {
        activeReviews().forEach { manager.cancel(it.tag, it.id) }
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (activeReviews().isNotEmpty() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
        assertTrue("Fixture review notifications must be removed", activeReviews().isEmpty())
    }
}

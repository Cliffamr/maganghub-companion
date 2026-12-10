package dev.kalane.maganghub

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Fixture sesi lokal dan notifikasi Android nyata; tanpa Activity, API, presensi, atau GPS. */
@RunWith(AndroidJUnit4::class)
class ReviewSessionInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val vault get() = SessionVault(context)
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val prefs get() = context.getSharedPreferences("maganghub_review_notification_state", Context.MODE_PRIVATE)
    private var isolated = false

    @Before fun isolateEmulatorSession() {
        assertFalse("Gunakan emulator kosong, bukan sesi akun nyata", vault.hasSession())
        isolated = true
        if (Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
            assertEquals(PackageManager.PERMISSION_GRANTED,
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS))
        }
        clearFixtures()
    }

    @After fun cleanup() { if (isolated) clearFixtures() }

    @Test fun replacingExistingCredentialsRemovesAllOldReviewsAndAdvancesGeneration() {
        vault.save(TOKEN_A, COOKIE)
        assertTrue("Fixture A harus menjadi sesi lokal valid", vault.hasSession())
        val versionA = AppState(context).sessionVersion
        seedReviewState(versionA)
        post("fixture-session:account-a", "Fixture account A")
        post("fixture-session:account-a:second", "Fixture account A second")
        assertEquals("Kedua notifikasi A harus benar-benar terposting sebelum pergantian sesi", 2, activeReviews().size)

        // Hanya token berubah; tidak ada LoginActivity atau bump generation manual yang menyamarkan bug.
        vault.save(TOKEN_B, COOKIE)

        await("Pergantian sesi harus menghapus semua notifikasi di review_updates") { activeReviews().isEmpty() }
        assertTrue("Sesi B harus tetap tersimpan", vault.hasSession())
        assertTrue("Penggantian kredensial harus menaikkan sessionVersion", AppState(context).sessionVersion > versionA)
        assertTrue("Baseline dan antrean ulasan akun A harus dihapus", prefs.all.isEmpty())
    }

    @Test fun savingIdenticalCredentialsPreservesCurrentReviewAndGeneration() {
        vault.save(TOKEN_A, COOKIE)
        assertTrue("Fixture A harus menjadi sesi lokal valid", vault.hasSession())
        val versionA = AppState(context).sessionVersion
        seedReviewState(versionA)
        val reviewState = prefs.all.toMap()
        val posted = post("fixture-session:unchanged", "Fixture account A")
        val identity = posted.tag to posted.id
        assertEquals(1, activeReviews().size)

        vault.save(TOKEN_A, COOKIE)

        // Amati sepanjang jendela, bukan hanya sebelum pembatalan asinkron diproses Android.
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS
        do {
            assertEquals("Kredensial identik tidak boleh mengganti generation", versionA, AppState(context).sessionVersion)
            assertTrue("Sesi identik harus tetap tersimpan", vault.hasSession())
            assertEquals("Kredensial identik tidak boleh menghapus baseline ulasan", reviewState, prefs.all)
            val reviews = activeReviews()
            assertEquals("Kredensial identik tidak boleh membatalkan notifikasi aktif", 1, reviews.size)
            assertEquals(identity, reviews.single().tag to reviews.single().id)
            assertEquals("Fixture account A", title(reviews.single()))
            Thread.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
    }

    private fun seedReviewState(version: Long) {
        assertTrue(ReviewNotificationStore(context).apply(
            "fixture-session-account-a", version, mapOf("fixture-session-report-a" to "pending")
        ) { throw AssertionError("Baseline awal harus senyap") }.isEmpty())
        assertTrue("Baseline fixture harus benar-benar tersimpan", prefs.all.isNotEmpty())
    }

    private fun post(id: String, expectedTitle: String): StatusBarNotification {
        assertTrue("Izin notifikasi fixture harus memungkinkan posting", ReviewNotifications(context).show(
            id, expectedTitle, "Fixture lokal, bukan laporan nyata", "2026-12-10"
        ))
        await("NotificationManager harus memuat $expectedTitle sebelum pengujian sesi") {
            activeReviews().count { title(it) == expectedTitle } == 1
        }
        return activeReviews().single { title(it) == expectedTitle }
    }

    private fun activeReviews(): List<StatusBarNotification> = manager.activeNotifications
        .filter { it.notification.channelId == "review_updates" }

    private fun title(posted: StatusBarNotification): String? =
        posted.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    private fun clearFixtures() {
        vault.clear()
        ReviewNotificationStore(context).clear()
        ReviewNotifications(context).cancelAll()
        await("Notifikasi fixture sebelumnya harus selesai dibatalkan sebelum menghitung notifikasi") {
            activeReviews().isEmpty()
        }
        assertTrue("Cleanup harus menghapus kredensial fixture", !vault.hasSession())
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS
        while (!condition() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
        assertTrue(message, condition())
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val TOKEN_A = "fixture-review-session-account-a-not-a-real-credential"
        const val TOKEN_B = "fixture-review-session-account-b-not-a-real-credential"
        const val COOKIE = "fixture_review_refresh=not-a-real-credential"
    }
}

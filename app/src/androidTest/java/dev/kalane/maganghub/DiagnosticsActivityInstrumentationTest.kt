package dev.kalane.maganghub

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiagnosticsActivityInstrumentationTest {
    @Test fun statusDikelompokkanPadaDuaBagianNative() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SessionVault(context).clear()
        AppState(context).lastHttpStatus = 403
        ActivityScenario.launch(DiagnosticsActivity::class.java).use { scenario ->
            waitLoaded(scenario)
            scenario.onActivity { activity ->
                val textViews = descendants(activity.window.decorView).filterIsInstance<TextView>()
                assertEquals(1, textViews.count { it.text.toString() == "Akun & server" })
                assertEquals(1, textViews.count { it.text.toString() == "Perangkat & izin" })
                assertTrue(textViews.any { it.text.contains("HTTP terakhir: 403: Akses ditolak; periksa sesi atau hak akun") })
            }
        }
    }

    @Test fun layarNativeDanSalinanAmanTanpaPermintaanOtomatis() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SessionVault(context).clear()
        val state = AppState(context)
        state.clearStatus()
        val sentinel = "RAHASIA-password-token-ID-772-laporan-koordinat"
        state.lastMessage = sentinel
        state.lastHttpStatus = 403
        val type = try { Class.forName("dev.kalane.maganghub.DiagnosticsActivity").asSubclass(Activity::class.java) }
        catch (_: ClassNotFoundException) { fail("DiagnosticsActivity belum tersedia"); throw AssertionError() }
        ActivityScenario.launch<Activity>(Intent(context, type)).use { scenario ->
            val deadline = android.os.SystemClock.elapsedRealtime() + 5000
            var loaded = false
            while (!loaded && android.os.SystemClock.elapsedRealtime() < deadline) {
                scenario.onActivity { activity ->
                    loaded = reportText(activity.window.decorView).contains("403:")
                }
                if (!loaded) Thread.sleep(50)
            }
            assertTrue("Snapshot lokal tidak muncul", loaded)
            awaitFocus(scenario)
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                assertFalse("WebView tidak diizinkan", descendants(root).any { it is WebView })
                val text = reportText(root)
                listOf("Versi aplikasi", "Sesi lokal", "Verifikasi sesi", "HTTP terakhir", "Jam penempatan", "Zona penempatan",
                    "Usia sinkronisasi status", "Jaringan internet", "Jaringan tervalidasi", "Transport jaringan", "Lokasi presisi",
                    "Lokasi perkiraan", "Lokasi latar", "Provider GPS", "Lokasi Wi-Fi/seluler", "Izin notifikasi", "Notifikasi aplikasi", "Kanal pengingat",
                    "Kanal alarm", "Kanal koneksi", "Kanal hasil laporan", "Kanal tinjauan", "Alarm tepat", "Optimasi baterai")
                    .forEach { assertTrue("Label hilang: $it", text.contains("$it:")) }
                assertFalse(text.contains(sentinel))
                root.findViewWithTag<View>("diagnostics-refresh").performClick()
                root.findViewWithTag<View>("diagnostics-copy").performClick()
                val copied = activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
                assertEquals(text, copied)
                assertFalse(copied.contains(sentinel))
                assertNotNull(root.findViewWithTag<View>("diagnostics-back"))
            }
            Thread.sleep(300)
            assertEquals("Refresh lokal tidak boleh memanggil API", sentinel, state.lastMessage)
            assertEquals(403, state.lastHttpStatus)
            assertEquals(0L, state.lastCheckedAt)
        }
    }
    @Test fun queuedLocalResultCannotPublishPreviousSession() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SessionVault(context).clear()
        val state = AppState(context)
        val generation = state.sessionVersion
        state.lastHttpStatus = 201
        state.lastMessage = "synthetic-no-api"
        ActivityScenario.launch(DiagnosticsActivity::class.java).use { scenario ->
            waitLoaded(scenario)
            scenario.onActivity { activity ->
                activity.window.decorView.findViewWithTag<View>("diagnostics-refresh").performClick()
                val executor = DiagnosticsActivity::class.java.getDeclaredField("executor").apply { isAccessible = true }.get(activity) as java.util.concurrent.ExecutorService
                val collected = java.util.concurrent.CountDownLatch(1)
                executor.execute { collected.countDown() }
                assertTrue("IO complete while main callback blocked", collected.await(5, java.util.concurrent.TimeUnit.SECONDS))
                synchronized(SessionVault.SESSION_LOCK) { state.sessionVersion = generation + 1; state.lastHttpStatus = 403 }
            }
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val text = reportText(activity.window.decorView)
                assertFalse("Previous generation HTTP result must not publish", text.contains("HTTP terakhir: 201:"))
                assertTrue(text.contains("Verifikasi sesi: Belum diverifikasi"))
            }
            assertEquals("synthetic-no-api", state.lastMessage)
        }
    }
    @Test fun copyingVerifiedReportAfterSessionChangeInvalidatesIt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SessionVault(context).clear()
        val state = AppState(context)
        val generation = state.sessionVersion
        state.lastMessage = "synthetic-no-api"
        ActivityScenario.launch(DiagnosticsActivity::class.java).use { scenario ->
            waitLoaded(scenario)
            scenario.onActivity { activity ->
                DiagnosticsActivity::class.java.getDeclaredMethod("renderReport", Map::class.java).apply { isAccessible = true }
                    .invoke(activity, mapOf("sessionPresent" to true, "verified" to true))
                assertTrue(reportText(activity.window.decorView).contains("Terverifikasi pada pemeriksaan eksplisit terakhir"))
                synchronized(SessionVault.SESSION_LOCK) { state.sessionVersion = generation + 1 }
                activity.window.decorView.findViewWithTag<View>("diagnostics-copy").performClick()
                val copied = activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
                assertTrue("Stale verification must not reach clipboard", copied.contains("Verifikasi sesi: Belum diverifikasi"))
                assertFalse(reportText(activity.window.decorView).contains("Terverifikasi pada"))
            }
            assertEquals("synthetic-no-api", state.lastMessage)
        }
    }
    private fun waitLoaded(scenario: ActivityScenario<DiagnosticsActivity>) {
        val deadline = android.os.SystemClock.elapsedRealtime() + 5000
        var ready = false
        while (!ready && android.os.SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity { ready = it.window.decorView.findViewWithTag<View>("diagnostics-refresh").isEnabled }
            if (!ready) Thread.sleep(25)
        }
        assertTrue("Initial local snapshot loaded", ready)
        awaitFocus(scenario)
    }
    private fun <A : Activity> awaitFocus(scenario: ActivityScenario<A>) {
        val deadline = android.os.SystemClock.elapsedRealtime() + 5000
        var focused = false
        while (!focused && android.os.SystemClock.elapsedRealtime() < deadline) {
            scenario.onActivity { focused = it.hasWindowFocus() }
            if (!focused) Thread.sleep(25)
        }
        assertTrue("Clipboard and native interaction require actual window focus", focused)
    }
    private fun reportText(root: View): String {
        val report = root.findViewWithTag<ViewGroup>("diagnostics-report")
        return (0 until report.childCount).joinToString("\n\n") { index ->
            descendants(report.getChildAt(index)).filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }
        }
    }
    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
}

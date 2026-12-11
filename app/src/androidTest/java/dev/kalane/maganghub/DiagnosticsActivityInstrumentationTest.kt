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
                    loaded = activity.window.decorView.findViewWithTag<TextView>("diagnostics-report")?.text?.contains("403 —") == true
                }
                if (!loaded) Thread.sleep(50)
            }
            assertTrue("Snapshot lokal tidak muncul", loaded)
            scenario.onActivity { activity ->
                val root = activity.window.decorView
                assertFalse("WebView tidak diizinkan", descendants(root).any { it is WebView })
                val text = root.findViewWithTag<TextView>("diagnostics-report").text.toString()
                listOf("Versi aplikasi", "Sesi lokal", "Verifikasi sesi", "HTTP terakhir", "Jam penempatan", "Zona penempatan",
                    "Usia sinkronisasi status", "Jaringan internet", "Jaringan tervalidasi", "Transport jaringan", "Lokasi presisi",
                    "Lokasi perkiraan", "Lokasi latar", "Provider GPS", "Izin notifikasi", "Notifikasi aplikasi", "Kanal pengingat",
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
    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
}

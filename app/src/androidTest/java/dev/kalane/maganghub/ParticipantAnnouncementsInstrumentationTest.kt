package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ParticipantAnnouncementsInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun isolateAccount() { SessionVault(context).clear() }
    @After fun clearAccount() { SessionVault(context).clear() }

    private fun activityType(): Class<out Activity> {
        val type = try { Class.forName("dev.kalane.maganghub.ParticipantAnnouncementsActivity") }
        catch (_: ClassNotFoundException) { fail("Native participant announcement screen is missing"); error("unreachable") }
        return type.asSubclass(Activity::class.java)
    }
    private fun render(activity: Activity, rows: List<ParticipantAnnouncement>) {
        activity.javaClass.getDeclaredMethod("renderAnnouncements", List::class.java)
            .apply { isAccessible = true }.invoke(activity, rows)
    }

    @Test fun nativeAnnouncementScreenDisplaysFullOwnNoticeWithoutWebViewOrEditor() {
        ActivityScenario.launch(activityType()).use { scenario ->
            scenario.onActivity { activity ->
                render(activity, listOf(ParticipantAnnouncement("fixture-notice", "Pengumuman resmi pengujian",
                    "Isi pengumuman fixture tanpa akun atau permintaan API resmi.", "INFORMATION")))
                val views = views(activity.window.decorView)
                val labels = views.filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue("Pengumuman" in labels)
                assertTrue("Pengumuman resmi pengujian" in labels)
                assertTrue("Isi pengumuman fixture tanpa akun atau permintaan API resmi." in labels)
                assertFalse(views.any { it is WebView || it is EditText })
                assertFalse(labels.any { it.contains("Simpan dan Kirim") || it.contains("GPS") })
            }
        }
    }

    @Test fun emptyAnnouncementsShowExplicitEmptyStateNotDemoContent() {
        ActivityScenario.launch(activityType()).use { scenario ->
            scenario.onActivity { activity ->
                render(activity, emptyList())
                assertTrue(views(activity.window.decorView).filterIsInstance<TextView>()
                    .any { it.text.toString() == "Belum ada pengumuman untuk akun Anda." })
            }
        }
    }

    @Test fun unauthenticatedScreenOffersOnlyOfficialLoginAndNoSensitiveContent() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(LoginActivity::class.java.name, null, true)
        try {
            ActivityScenario.launch(activityType()).use { scenario ->
                instrumentation.waitForIdleSync()
                scenario.onActivity { activity ->
                    val labels = views(activity.window.decorView).filterIsInstance<TextView>()
                    assertTrue(labels.any { it.text.toString().contains("Login resmi diperlukan") })
                    val login = labels.first { it.text.toString() == "Login resmi" }
                    assertTrue(login.performClick())
                    assertEquals(1, monitor.hits)
                }
            }
        } finally { instrumentation.removeMonitor(monitor) }
    }

    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}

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
    @Before fun isolateAccount() { SessionVault(context).clear(); context.getSharedPreferences("participant_view_state", Context.MODE_PRIVATE).edit().clear().commit() }
    @After fun clearAccount() { SessionVault(context).clear() }

    private fun activityType(): Class<out Activity> {
        val type = try { Class.forName("dev.kalane.maganghub.ParticipantAnnouncementsActivity") }
        catch (_: ClassNotFoundException) { fail("Native participant announcement screen is missing"); error("unreachable") }
        return type.asSubclass(Activity::class.java)
    }
    private fun render(activity: Activity, rows: List<ParticipantAnnouncement>) {
        (activity as ParticipantAnnouncementsActivity).renderAnnouncements(rows)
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

    @Test fun severityAndUnreadFingerprintAreVisibleAndScopedToAccount() {
        ActivityScenario.launch(activityType()).use { scenario ->
            scenario.onActivity { raw ->
                val activity = raw as ParticipantAnnouncementsActivity
                fun show(account: String, body: String = "Isi fixture") {
                    activity.renderAccountAnnouncements(account,
                        listOf(ParticipantAnnouncement("fixture-notice", "Judul fixture", body, "ERROR")))
                }
                show("fixture-account-a")
                var labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue("Penting" in labels)
                assertTrue(labels.any { it.contains("1 pengumuman") && it.contains("1 belum dibaca") })
                show("fixture-account-a")
                labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                // Rendering alone must not claim that an offscreen item was read.
                assertTrue(labels.any { it.contains("1 belum dibaca") })
                show("fixture-account-b")
                assertTrue(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString().contains("1 belum dibaca") })
            }
        }
    }

    @Test fun visibleNoticeBecomesReadWhileChangedContentAndDifferentAccountStayNew() {
        val first = ParticipantAnnouncement("fixture-notice", "Judul fixture", "Isi terlihat", "ERROR")
        val state = ParticipantViewState(context)
        ActivityScenario.launch(activityType()).use { scenario ->
            scenario.onActivity { (it as ParticipantAnnouncementsActivity).renderAccountAnnouncements("fixture-account-a", listOf(first)) }
            val deadline = android.os.SystemClock.elapsedRealtime() + 5_000
            while (!state.announcementRead("fixture-account-a", first) && android.os.SystemClock.elapsedRealtime() < deadline) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                Thread.sleep(50)
            }
            var diagnostic = ""
            scenario.onActivity { activity ->
                val labels = views(activity.window.decorView).filterIsInstance<TextView>()
                diagnostic = "focus=${activity.hasWindowFocus()}, labels=${labels.map { it.text.toString() }}, bodyRect=" +
                    labels.firstOrNull { it.text.toString() == first.body }?.let { view ->
                        val rect = android.graphics.Rect(); val visible = view.getGlobalVisibleRect(rect)
                        "visible=$visible, shown=${view.isShown}, rect=$rect, size=${view.width}x${view.height}"
                    }
            }
            assertTrue("Only an actually visible notice may become read: $diagnostic", state.announcementRead("fixture-account-a", first))
            assertFalse(state.announcementRead("fixture-account-a", first.copy(body = "Isi berubah")))
            assertFalse(state.announcementRead("fixture-account-b", first))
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

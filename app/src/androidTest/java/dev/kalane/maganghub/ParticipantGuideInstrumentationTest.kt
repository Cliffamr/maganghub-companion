package dev.kalane.maganghub

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Offline native guide: no live login, provider API, business mutation or test data in production. */
@RunWith(AndroidJUnit4::class)
class ParticipantGuideInstrumentationTest {
    private fun activityType(): Class<out Activity> {
        val type = try { Class.forName("dev.kalane.maganghub.ParticipantGuideActivity") }
        catch (_: ClassNotFoundException) { fail("Layar Panduan Peserta native belum tersedia"); error("unreachable") }
        return type.asSubclass(Activity::class.java)
    }

    @Test fun guideRendersPublishedParticipantTextOfflineWithoutWebViewOrLogin() {
        ActivityScenario.launch(activityType()).use { scenario ->
            scenario.onActivity { activity ->
                val views = views(activity.window.decorView)
                val labels = views.filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue("Panduan Peserta" in labels)
                assertTrue(labels.any { it.contains("Monev membantu Peserta menjalani kegiatan magang sehari-hari") })
                assertTrue("Daftar topik" in labels)
                assertTrue("Lihat panduan lengkap" in labels)
                assertTrue("Unduh PDF" in labels)
                assertFalse(views.any { it is WebView })
                assertFalse(labels.any { it == "Login resmi" || it == "Mentor" || it == "Operator" || it == "Supervisi" || it == "PPK" })
            }
        }
    }

    private fun views(view: View): List<View> = if (view.visibility != View.VISIBLE) emptyList() else
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}

package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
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
class EvaluationInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun isolate() { SessionVault(context).clear() }
    @After fun cleanup() { SessionVault(context).clear() }
    private fun activityType(): Class<out Activity> {
        val type = try { Class.forName("dev.kalane.maganghub.EvaluationActivity") }
        catch (_: ClassNotFoundException) { fail("EvaluationActivity native belum diimplementasikan"); error("unreachable") }
        return type.asSubclass(Activity::class.java)
    }
    private fun snapshot(): Any {
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                assertEquals("GET", request.method); assertNull(request.body)
                return AttendanceResponse(200, if (request.path == "/users/me")
                    """{"data":{"id":"synthetic-own","user_type":"peserta","internship_start_date":"2028-01-31","internship_end_date":"2028-04-02","mentor_name":"Mentor Sintetis"}}"""
                    else """{"data":[{"start_date":"2028-01-31","end_date":"2028-02-28","state":"COMPLETED","completed_at":"2028-02-28T08:15:00Z","attendance_discipline_grade":"EXCELLENT","learning_focus":"<b>Fokus sintetis</b>","mentor_feedback":"Komentar sintetis"}],"page":1,"page_size":100}""")
            }
        }
        val type = Class.forName("dev.kalane.maganghub.EvaluationRepository")
        val repository = type.getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(transport)
        return type.getMethod("load", String::class.java).invoke(repository, "1")
    }
    private fun views(v: View): List<View> = if (v.visibility != View.VISIBLE) emptyList() else listOf(v) +
        if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    @Test fun nativeReadonlyFullTextAndAccessiblePeriodNavigation() {
        val data = snapshotAfterClassAssertion()
        ActivityScenario.launch(activityType()).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                activity.javaClass.getDeclaredMethod("renderEvaluation", data.javaClass).apply { isAccessible = true }.invoke(activity, data)
                val all = views(activity.window.decorView)
                val labels = all.filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(labels.contains("Evaluasi Bulanan"))
                assertTrue(labels.any { it.contains("Selesai") })
                assertTrue(labels.any { it.contains("Kehadiran dan disiplin") && it.contains("Sangat Baik / SB") })
                assertTrue(labels.any { it.contains("<b>Fokus sintetis</b>") })
                assertTrue(labels.any { it.contains("Komentar sintetis") })
                assertFalse(all.any { it is WebView || it is EditText })
                assertFalse(labels.any { it.contains("Simpan") || it.contains("Unduh") })
                assertTrue(all.any { it.contentDescription?.toString() == "Periode berikutnya" })
                assertTrue(all.filterIsInstance<TextView>().filter { it.text.toString().contains("sintetis") }.all { it.maxLines > 1 })
            }
        }
    }
    private fun snapshotAfterClassAssertion(): Any { activityType(); return snapshot() }
    @Test fun unauthenticatedHasOfficialLoginWithoutNetworkOrFixtureContent() {
        ActivityScenario.launch(activityType()).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(labels.any { it.contains("Login resmi diperlukan") })
                assertTrue(labels.contains("Login resmi")); assertFalse(labels.any { it.contains("sintetis") })
            }
        }
    }
}

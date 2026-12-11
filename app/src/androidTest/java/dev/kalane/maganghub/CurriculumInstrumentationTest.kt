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
class CurriculumInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun isolate() { SessionVault(context).clear() }
    @After fun cleanup() { SessionVault(context).clear() }
    private fun activityType(): Class<out Activity> {
        val type = try { Class.forName("dev.kalane.maganghub.CurriculumActivity") }
        catch (_: ClassNotFoundException) { fail("CurriculumActivity native belum diimplementasikan"); error("unreachable") }
        return type.asSubclass(Activity::class.java)
    }
    private fun snapshot(): Any {
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                assertEquals("GET", request.method); assertNull(request.body)
                return AttendanceResponse(200, if (request.path == "/users/me")
                    """{"data":{"id":"synthetic-own","user_type":"peserta","internship_start_date":"2028-01-31","internship_end_date":"2028-04-02","mentor_name":"Mentor Sintetis"}}"""
                    else """{"data":{"curriculum":{"materials":[{"id":"synthetic-item","subject":"<b>Materi sintetis</b>","type":"theory","month":1,"duration_days_min":2,"duration_days_max":2,"description":"Deskripsi sintetis"}]},"learning_focus":{"content":"Fokus sintetis"}}}""")
            }
        }
        val type = Class.forName("dev.kalane.maganghub.CurriculumRepository")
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
                activity.javaClass.getDeclaredMethod("renderCurriculum", data.javaClass).apply { isAccessible = true }.invoke(activity, data)
                val all = views(activity.window.decorView)
                val labels = all.filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(labels.contains("Kurikulum Magang"))
                assertTrue(labels.any { it == "<b>Materi sintetis</b>" })
                assertTrue(labels.contains("Teori"))
                assertTrue(labels.any { it.contains("2 hari") })
                assertTrue(labels.any { it.contains("Fokus sintetis") })
                assertFalse(all.any { it is WebView || it is EditText })
                assertFalse(labels.any { it.contains("Simpan") || it.contains("Unduh") })
                assertTrue(all.any { it.contentDescription?.toString() == "Periode berikutnya" })
                assertTrue(all.filterIsInstance<TextView>().filter { it.text.toString().contains("sintetis") }.all { it.maxLines > 1 })
            }
        }
    }
    @Test fun empty404MissingPeriodAndNewPeriodNeverRetainPreviousMaterial() {
        ActivityScenario.launch(activityType()).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val screen = activity as CurriculumActivity
                val first = snapshot() as CurriculumSnapshot
                screen.renderCurriculum(first)
                assertFalse(views(activity.window.decorView).first { it.contentDescription == "Periode sebelumnya" }.isEnabled)
                screen.renderCurriculum(first.copy(selectedIndex = first.periods.lastIndex, materials = emptyList(), focus = "", state = "EMPTY"))
                var labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertFalse(labels.contains("<b>Materi sintetis</b>")); assertTrue(labels.any { it.contains("Belum ada materi") })
                assertTrue(labels.any { it.contains("Belum ada fokus pembelajaran") })
                assertFalse(views(activity.window.decorView).first { it.contentDescription == "Periode berikutnya" }.isEnabled)
                screen.renderCurriculum(first.copy(materials = emptyList(), focus = "", state = "NOT_AVAILABLE"))
                labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(labels.contains("Kurikulum belum tersedia untuk periode ini.")); assertFalse(labels.any { it.contains("Belum ada materi") })
                screen.renderCurriculum(first.copy(periods = emptyList(), materials = emptyList(), focus = "", state = "NO_PERIOD"))
                assertTrue(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString() == "Periode belum tersedia" })
            }
        }
    }
    @Test fun changedSessionDuringContextReadNeverProducesCurriculumSnapshot() {
        SessionVault(context).save("synthetic-curriculum-token", "")
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                return if (request.path == "/users/me") AttendanceResponse(200, """{"data":{"id":"synthetic-own","user_type":"peserta","internship_start_date":"2028-01-31","internship_end_date":"2028-04-02"}}""")
                else { AppState(context).bumpSessionVersion(); AttendanceResponse(200, """{"data":{"curriculum":{"materials":[]}}}""") }
            }
        }
        val type = Class.forName("dev.kalane.maganghub.CurriculumRepository")
        val source = type.getDeclaredConstructor(Context::class.java, AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(context, transport)
        try { type.getMethod("load", String::class.java).invoke(source, "1"); fail("Respons sesi lama tidak boleh dirender") }
        catch (e: java.lang.reflect.InvocationTargetException) { assertTrue(e.cause is AttendanceRepositoryException) }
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

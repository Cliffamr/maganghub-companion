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
                assertTrue(labels.contains("Kehadiran dan disiplin"))
                assertTrue(labels.contains("Sangat Baik / SB"))
                assertTrue(labels.any { it.contains("<b>Fokus sintetis</b>") })
                assertTrue(labels.any { it.contains("Komentar sintetis") })
                assertFalse(all.any { it is WebView || it is EditText })
                assertFalse(labels.any { it.contains("Simpan") || it.contains("Unduh") })
                assertTrue(all.any { it.contentDescription?.toString() == "Periode berikutnya" })
                assertTrue(all.filterIsInstance<TextView>().filter { it.text.toString().contains("sintetis") }.all { it.maxLines > 1 })
            }
        }
    }
    @Test fun finalRecordedEmptyAndErrorRemainDistinctReadonlyNativeCards() {
        ActivityScenario.launch(activityType()).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val screen = activity as EvaluationActivity
                val first = snapshot() as EvaluationSnapshot
                val last = first.copy(selectedIndex = first.periods.lastIndex, report = null, finalState = "READY", finalAssessment = EvaluationFinal("Baik / B", "3 April 2028 pukul 09:30 WIB", "Mentor Sintetis"))
                screen.renderEvaluation(last)
                var labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(labels.contains("Evaluasi Akhir")); assertTrue(labels.any { it.contains("Tercatat") && it.contains("09:30 WIB") && it.contains("Mentor Sintetis") })
                screen.renderEvaluation(last.copy(finalState = "EMPTY", finalAssessment = null))
                labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(labels.any { it.contains("Mentor belum mencatat nilai akhir.") })
                screen.renderEvaluation(last.copy(finalState = "ERROR", finalAssessment = null, finalError = "Gangguan sintetis"))
                labels = views(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
                assertTrue(labels.any { it.contains("Evaluasi akhir gagal dimuat") }); assertTrue(labels.contains("Coba lagi evaluasi akhir"))
                assertFalse(labels.any { it.contains("Mentor belum mencatat") || it.contains("Simpan") || it.contains("Unduh") })
            }
        }
    }
    @Test fun periodSwitchClearsPreviousMentorReportAndRespectsBounds() {
        ActivityScenario.launch(activityType()).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                val screen = activity as EvaluationActivity
                val first = snapshot() as EvaluationSnapshot
                screen.renderEvaluation(first)
                assertTrue(views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString().contains("Komentar sintetis") })
                assertFalse(views(activity.window.decorView).first { it.contentDescription == "Periode sebelumnya" }.isEnabled)
                screen.renderEvaluation(first.copy(selectedIndex = first.periods.lastIndex, report = null))
                val all = views(activity.window.decorView)
                assertFalse(all.filterIsInstance<TextView>().any { it.text.toString().contains("Komentar sintetis") })
                assertFalse(all.first { it.contentDescription == "Periode berikutnya" }.isEnabled)
                assertTrue(all.filterIsInstance<TextView>().any { it.text.toString().contains("Evaluasi belum tersedia") })
            }
        }
    }
    @Test fun placementServerClockUsesWibWitaWitDayBoundaryNotDeviceDate() {
        SessionVault(context).save("synthetic-evaluation-clock-token", "")
        for ((zone, open) in listOf("Asia/Jakarta" to false, "Asia/Makassar" to true, "Asia/Jayapura" to true)) {
            val elapsed = android.os.SystemClock.elapsedRealtime()
            assertTrue(AppState(context).recordServerClock("""{"data":{"datetime":"2028-02-20T16:00:00Z","timezone":"$zone"}}""", elapsed, elapsed))
            val transport = object : AttendanceTransport {
                override fun execute(request: AttendanceRequest) = AttendanceResponse(200, if (request.path == "/users/me") """{"data":{"id":"synthetic-own","user_type":"peserta","internship_start_date":"2028-01-31","internship_end_date":"2028-04-02"}}""" else """{"data":[],"page":1,"page_size":100}""")
            }
            val type = Class.forName("dev.kalane.maganghub.EvaluationRepository")
            val source = type.getDeclaredConstructor(Context::class.java, AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(context, transport)
            val snapshot = type.getMethod("load", String::class.java).invoke(source, "1") as EvaluationSnapshot
            assertEquals(open, snapshot.reminder == "Ingatkan Mentor untuk mengisi evaluasi")
            assertEquals(AppState(context).sessionVersion, snapshot.sessionVersion)
        }
        AppState(context).bumpSessionVersion()
    }
    @Test fun sessionChangeDuringFinalReadRejectsOldMonthlyAndFinalSnapshot() {
        SessionVault(context).save("synthetic-evaluation-session-token", "")
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse = when (request.path) {
                "/users/me" -> AttendanceResponse(200, """{"data":{"id":"synthetic-own","user_type":"peserta","program_participant_id":"synthetic-enrollment","internship_start_date":"2028-01-31","internship_end_date":"2028-04-02"}}""")
                "/final-assessments" -> { AppState(context).bumpSessionVersion(); AttendanceResponse(200, """{"data":[{"grade":"GOOD"}]}""") }
                else -> AttendanceResponse(200, """{"data":[],"page":1,"page_size":100}""")
            }
        }
        val type = Class.forName("dev.kalane.maganghub.EvaluationRepository")
        val source = type.getDeclaredConstructor(Context::class.java, AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(context, transport)
        try { type.getMethod("load", String::class.java).invoke(source, "3"); fail("Sesi berubah harus menolak snapshot") }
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

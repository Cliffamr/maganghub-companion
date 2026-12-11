package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Screenshot fixtures only: no session, live transport, submission, or location changes. */
@RunWith(AndroidJUnit4::class)
class ParticipantParityScreenshotTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device get() = UiDevice.getInstance(instrumentation)

    @Before fun isolate() = clearState()
    @After fun cleanup() = clearState()
    private fun clearState() {
        SessionVault(context).clear()
        // An absent server clock keeps MainActivity out of the JNI evaluation path.
        assertTrue(context.getSharedPreferences(APP_STATE_PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit())
        assertFalse(SessionVault(context).hasSession())
        assertNull(AppState(context).serverClock())
    }

    private val profile = """{"data":{"id":"fixture-participant","user_type":"peserta","schedule_id":"fixture-schedule","internship_start_date":"2028-01-31","internship_end_date":"2028-04-02","mentor_name":"Mentor Sintetis"}}"""
    private fun transport(vararg responses: Pair<String, String>): AttendanceTransport {
        val fixtures = mapOf("/users/me" to profile, *responses)
        return object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                assertEquals("GET", request.method)
                assertNull(request.body)
                return AttendanceResponse(200, fixtures[request.path]
                    ?: throw AssertionError("Unexpected fixture request: ${request.path}"))
            }
        }
    }

    @Test fun hubPerkembangan() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val label = views(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == "Perkembangan" }
                var target: View? = label
                while (target != null && !target.isClickable) target = target.parent as? View
                assertNotNull("Native navigation target", target)
                assertTrue(target!!.performClick())
                assertLabels(activity, "Perkembangan Magang", "Kurikulum", "Evaluasi Bulanan", "Uang Saku", "Survei")
                fixtureBanner(activity)
            }
            screenshot(scenario, "hub-perkembangan")
        }
    }

    @Test fun kurikulumDanFokus() {
        val snapshot = CurriculumRepository(transport(
            "/participants/fixture-participant/periods/2028-01-31/curriculum" to
                """{"data":{"curriculum":{"materials":[{"id":"fixture-material","subject":"Materi sintetis","type":"theory","month":1,"duration_days_min":2,"duration_days_max":2,"description":"Latihan pembelajaran sintetis"}]},"learning_focus":{"content":"Fokus pembelajaran sintetis"}}}"""
        )).load("1")
        launch(CurriculumActivity::class.java) { scenario ->
            scenario.onActivity { activity ->
                activity.renderCurriculum(snapshot)
                assertLabels(activity, "Kurikulum Magang", "Materi sintetis", "Fokus Pembelajaran · Opsional", "Fokus pembelajaran sintetis")
                assertTrue(labels(activity).contains("Teori")); assertTrue(labels(activity).any { it.contains("2 hari") })
                assertFalse(views(activity.window.decorView).any { it is EditText })
                fixtureBanner(activity)
            }
            screenshot(scenario, "kurikulum-fokus")
            scenario.onActivity { activity ->
                views(activity.window.decorView).filterIsInstance<ScrollView>().single().fullScroll(View.FOCUS_DOWN)
            }
            screenshot(scenario, "fokus-pembelajaran", "Fokus pembelajaran sintetis")
        }
    }

    @Test fun evaluasiBulanan() {
        val snapshot = EvaluationRepository(transport("/monthly-reports" to
            """{"data":[{"start_date":"2028-01-31","end_date":"2028-02-28","state":"COMPLETED","completed_at":"2028-02-28T08:15:00Z","attendance_discipline_grade":"EXCELLENT","learning_focus":"Fokus sintetis","mentor_feedback":"Komentar mentor sintetis"}],"page":1,"page_size":100}"""
        )).load("1")
        launch(EvaluationActivity::class.java) { scenario ->
            scenario.onActivity { activity ->
                activity.renderEvaluation(snapshot)
                assertLabels(activity, "Evaluasi Bulanan", "Penilaian Mentor", "Kehadiran dan disiplin", "Komentar Mentor", "Komentar mentor sintetis")
                assertTrue(labels(activity).any { it.contains("Selesai") })
                assertTrue(labels(activity).any { it.contains("Sangat Baik / SB") })
                assertFalse(views(activity.window.decorView).any { it is EditText })
                fixtureBanner(activity)
            }
            screenshot(scenario, "evaluasi-bulanan")
        }
    }

    @Test fun uangSakuRekeningMasked() {
        val snapshot = AllowanceRepository(transport(
            "/payment/claims" to """{"data":[{"id":"fixture-claim"}],"total":1}""",
            "/payment/claims/fixture-claim" to """{"data":{"id":"fixture-claim","submitted_at":"2028-02-27T09:00:00+07:00","total_working_days":20,"payable_days":18,"bank_account_snapshot":{"bank_name":"BANK SINTETIS","account_number":"000012345678","account_holder_name":"PENERIMA SINTETIS"}}}"""
        )).load("2028-01-31", "2028-02-27")
        launch(AllowanceActivity::class.java) { scenario ->
            scenario.onActivity { activity ->
                activity.renderAllowance(snapshot)
                assertLabels(activity, "Uang Saku", "Pembayaran uang saku telah diajukan", "Hari dibayar", "Rekening snapshot saat diajukan")
                val text = labels(activity).joinToString("\n")
                assertTrue(text.contains("BANK SINTETIS"))
                assertTrue(text.contains("•••• 5678"))
                assertFalse(text.contains("000012345678"))
                assertFalse(views(activity.window.decorView).any { it is EditText })
                fixtureBanner(activity)
            }
            screenshot(scenario, "uang-saku")
            scenario.onActivity { activity ->
                views(activity.window.decorView).filterIsInstance<ScrollView>().single().fullScroll(View.FOCUS_DOWN)
            }
            screenshot(scenario, "uang-saku-masked", "•••• 5678")
        }
    }

    @Test fun surveiFormNative() {
        val detail = JSONObject("""{"id":"fixture-survey","version_id":1,"schema":{"title":"Survei sintetis","elements":[{"type":"text","name":"note","title":"Catatan sintetis","isRequired":true},{"type":"boolean","name":"useful","title":"Pembelajaran bermanfaat"}]}}""")
        launch(SurveyActivity::class.java) { scenario ->
            scenario.onActivity { activity ->
                // Existing renderer is private; reflection is confined to this test, not a production hook.
                SurveyActivity::class.java.getDeclaredMethod("renderSurvey", JSONObject::class.java)
                    .apply { isAccessible = true }.invoke(activity, detail)
                assertLabels(activity, "Survei", "Survei sintetis", "Catatan sintetis *", "Pembelajaran bermanfaat", "Kirim jawaban")
                val all = views(activity.window.decorView)
                assertTrue(all.any { it is EditText })
                assertTrue(all.any { it is RadioGroup })
                assertFalse(labels(activity).any { it.contains("berhasil dikirim", true) })
                fixtureBanner(activity)
                // Do not click submit: these screenshots prove rendering, not provider success.
            }
            screenshot(scenario, "survei-native")
        }
    }

    private fun <A : ParticipantScreenActivity> launch(type: Class<A>, block: (ActivityScenario<A>) -> Unit) {
        ActivityScenario.launch(type).use { scenario ->
            // Drain the asynchronous unauthenticated reload before direct fixture rendering.
            var ready = false
            val deadline = android.os.SystemClock.uptimeMillis() + 3_000
            while (!ready && android.os.SystemClock.uptimeMillis() < deadline) {
                instrumentation.waitForIdleSync()
                scenario.onActivity { ready = labels(it).any { text -> text.contains("Login resmi diperlukan") } }
                if (!ready) android.os.SystemClock.sleep(25)
            }
            assertTrue("Unauthenticated initial screen did not settle", ready)
            assertFalse(SessionVault(context).hasSession())
            block(scenario)
        }
    }

    private fun <A : Activity> screenshot(scenario: ActivityScenario<A>, name: String, vararg visibleText: String) {
        val frame = CountDownLatch(1)
        scenario.onActivity { activity ->
            val root = activity.window.decorView
            root.postOnAnimation { root.postOnAnimation { frame.countDown() } }
        }
        assertTrue("Layout frame timed out: $name", frame.await(3, TimeUnit.SECONDS))
        instrumentation.waitForIdleSync()
        device.waitForIdle(1_000)
        scenario.onActivity { activity ->
            assertFalse(activity.isFinishing || activity.isDestroyed)
            assertTrue(activity.window.decorView.isLaidOut)
            assertTrue(activity.window.decorView.width > 0 && activity.window.decorView.height > 0)
            assertFalse("Native screen must not contain WebView", views(activity.window.decorView).any { it is WebView })
            assertLabels(activity, "FIXTURE UJI · Data sintetis · Bukan data akun")
            visibleText.forEach { expected ->
                assertTrue("Screenshot text is offscreen: $expected", views(activity.window.decorView)
                    .filterIsInstance<TextView>().any { it.text.contains(expected) && it.getGlobalVisibleRect(android.graphics.Rect()) })
            }
        }
        val path = "/sdcard/Download/participant-parity-fixture-$name.png"
        // UiAutomation does not preserve shell quoting; execute fixed commands separately.
        val directoryOutput = device.executeShellCommand("timeout 5 mkdir -p /sdcard/Download").trim()
        assertEquals("Screenshot directory: $directoryOutput", "", directoryOutput)
        val captureOutput = device.executeShellCommand("timeout 5 screencap -p $path").trim()
        assertEquals("Screenshot capture: $captureOutput", "", captureOutput)
        val size = device.executeShellCommand("timeout 5 stat -c %s $path").trim().toLongOrNull()
        assertTrue("Screenshot missing or empty: $path", size != null && size > 0L)
        assertFalse(SessionVault(context).hasSession())
    }

    private fun fixtureBanner(activity: Activity) {
        activity.addContentView(TextView(activity).apply {
            text = "FIXTURE UJI · Data sintetis · Bukan data akun"
            setTextColor(Color.BLACK); setBackgroundColor(Color.YELLOW)
            textSize = 12f; gravity = Gravity.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }
    private fun assertLabels(activity: Activity, vararg expected: String) {
        val labels = labels(activity)
        expected.forEach { assertTrue("Missing native label: $it", it in labels) }
        assertFalse("No WebView fallback", views(activity.window.decorView).any { it is WebView })
    }
    private fun labels(activity: Activity) = views(activity.window.decorView).filterIsInstance<TextView>()
        .filter { it.visibility == View.VISIBLE }.map { it.text.toString() }
    private fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup)
        (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
}

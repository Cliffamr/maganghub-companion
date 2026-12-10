package dev.kalane.maganghub

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Synthetic local sessions and transport only; no production HTTP. */
class SurveyReviewInstrumentationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val schema = """{"elements":[{"type":"text","name":"note"}]}"""
    private fun field(target: Any, name: String) = target.javaClass.getDeclaredField(name).apply { isAccessible = true }
    private fun memory(a: Activity): Any = field(a, "memory").get(a)!!
    private fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
    private fun detail(id: String = "A", body: String = schema) = JSONObject().put("id", id).put("version_id", 1).put("schema", JSONObject(body))
    private fun render(a: Activity, data: JSONObject) = a.javaClass.getDeclaredMethod("renderSurvey", JSONObject::class.java).apply { isAccessible = true }.invoke(a, data)
    private fun result(status: String): Any = Class.forName("dev.kalane.maganghub.SurveyRepository\$Submission")
        .getDeclaredConstructor(String::class.java, String::class.java).newInstance(status, "Synthetic $status")
    private fun launch(block: (ActivityScenario<out Activity>) -> Unit) {
        ActivityScenario.launch(Class.forName("dev.kalane.maganghub.SurveyActivity").asSubclass(Activity::class.java)).use {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync(); block(it)
        }
    }
    @Before fun isolate() { SessionVault(context).clear(); context.getSharedPreferences("maganghub_survey_dispatch", 0).edit().clear().commit() }
    @After fun cleanup() { SessionVault(context).clear(); context.getSharedPreferences("maganghub_survey_dispatch", 0).edit().clear().commit() }
    private class Transport(private val account: String) : AttendanceTransport {
        var puts = 0
        var completed = false
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            if (request.method == "PUT") { puts++; throw AttendanceTransportException(true) }
            return AttendanceResponse(200, when (request.path) {
                "/users/me" -> JSONObject().put("data", JSONObject().put("id", account).put("user_type", "peserta")).toString()
                "/surveys" -> """{"data":[{"id":"A","state":"${if (completed) "COMPLETED" else "AVAILABLE"}"}]}"""
                "/surveys/A" -> """{"data":{"id":"A","version_id":1,"schema":{"elements":[{"type":"text","name":"note"}]}}}"""
                else -> error("Unexpected synthetic path")
            })
        }
    }
    private fun ready(t: Transport): Any {
        val r = Class.forName("dev.kalane.maganghub.SurveyRepository").getDeclaredConstructor(Context::class.java, AttendanceTransport::class.java)
            .apply { isAccessible = true }.newInstance(context, t)
        r.javaClass.getMethod("load").invoke(r)
        if (!t.completed) r.javaClass.getMethod("detail", Any::class.java).invoke(r, "A")
        return r
    }
    private fun submit(r: Any): String {
        val value = r.javaClass.getMethod("submit", JSONObject::class.java, Boolean::class.javaPrimitiveType).invoke(r, JSONObject().put("note", "Synthetic"), true)
        return value.javaClass.getMethod("getStatus").invoke(value) as String
    }
    @Test fun uncertainSurvivesSameAccountReloginButDoesNotBlockAnotherAccount() {
        SessionVault(context).save("synthetic-survey-first", "")
        val first = Transport("synthetic-account-A")
        assertEquals("UNCERTAIN", submit(ready(first))); assertEquals(1, first.puts)
        // Simulate process death: only the persisted dispatch marker may prevent another PUT.
        val flights = Class.forName("dev.kalane.maganghub.SurveyRepository").getDeclaredField("flights").apply { isAccessible = true }.get(null) as MutableMap<*, *>
        synchronized(flights) { flights.clear() }
        SessionVault(context).clear(); AppState(context).bumpSessionVersion()
        SessionVault(context).save("synthetic-survey-second", "")
        val again = Transport("synthetic-account-A")
        assertEquals("UNCERTAIN", submit(ready(again)))
        assertEquals("Same verified account must not dispatch twice", 0, again.puts)
        val disk = context.getSharedPreferences("maganghub_survey_dispatch", 0).all.toString()
        assertFalse(disk.contains("synthetic-account")); assertFalse(disk.contains("synthetic-survey")); assertFalse(disk.contains("note"))
        SessionVault(context).clear(); AppState(context).bumpSessionVersion()
        SessionVault(context).save("synthetic-survey-third", "")
        val other = Transport("synthetic-account-B")
        assertEquals("UNCERTAIN", submit(ready(other))); assertEquals(1, other.puts)
    }
    private fun rotatedChoice(type: String, answer: Any, verify: (List<View>) -> Unit) = launch { scenario ->
        val data = detail(body = """{"elements":[{"type":"$type","name":"pick","choices":[{"value":1,"text":"Number"},{"value":"1","text":"String"}]}]}""")
        scenario.onActivity { a -> field(memory(a), "answers").set(memory(a), JSONObject().put("pick", answer)); render(a, data) }
        scenario.recreate(); InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        scenario.onActivity { a -> render(a, data); verify(views(a.window.decorView)) }
    }
    @Test fun radioRetainsNumberNotStringAfterRotation() = rotatedChoice("radiogroup", 1) { all ->
        val radios = all.filterIsInstance<RadioButton>()
        assertTrue(radios.single { it.text == "Number" }.isChecked); assertFalse(radios.single { it.text == "String" }.isChecked)
    }
    @Test fun dropdownRetainsStringNotNumberAfterRotation() = rotatedChoice("dropdown", "1") { all ->
        assertEquals("String", all.filterIsInstance<Spinner>().single().selectedItem)
    }
    @Test fun checkboxRetainsNumberNotStringAfterRotation() = rotatedChoice("checkbox", JSONArray().put(1)) { all ->
        val checks = all.filterIsInstance<CheckBox>()
        assertTrue(checks.single { it.text == "Number" }.isChecked); assertFalse(checks.single { it.text == "String" }.isChecked)
    }
    private fun scopedResult(status: String) = launch { scenario -> scenario.onActivity { a ->
        render(a, detail("A")); field(memory(a), "result").set(memory(a), result(status))
        render(a, detail("B"))
        assertTrue("A must not block B", views(a.window.decorView).filterIsInstance<Button>().any { it.text == "Kirim jawaban" })
        render(a, detail("A"))
        assertFalse("Returning to A must retain its block", views(a.window.decorView).filterIsInstance<Button>().any { it.text == "Kirim jawaban" })
    } }
    @Test fun completedResultDoesNotBlockAnotherSurvey() = scopedResult("COMPLETED")
    @Test fun uncertainResultDoesNotBlockAnotherSurvey() = scopedResult("UNCERTAIN")
    @Test fun sessionChangeDiscardsRetainedRepositoryDraftAndResultBeforeRetry() = launch { scenario -> scenario.onActivity { a ->
        render(a, detail())
        val retained = memory(a)
        val oldRepository = Class.forName("dev.kalane.maganghub.SurveyRepository").getDeclaredConstructor(AttendanceTransport::class.java)
            .apply { isAccessible = true }.newInstance(Transport("synthetic-old-account"))
        field(retained, "repository").set(retained, oldRepository)
        field(retained, "answers").set(retained, JSONObject().put("note", "old-account-draft"))
        field(retained, "result").set(retained, result("UNCERTAIN"))
        field(retained, "sending").setBoolean(retained, true)
        AppState(context).bumpSessionVersion()
        a.javaClass.getDeclaredMethod("reload").apply { isAccessible = true }.invoke(a)
        val current = memory(a)
        assertNull("Old repository must be discarded", field(current, "repository").get(current))
        assertNull(field(current, "detail").get(current)); assertNull(field(current, "result").get(current))
        assertEquals(0, (field(current, "answers").get(current) as JSONObject).length())
        assertFalse(field(current, "sending").getBoolean(current))
    } }
}

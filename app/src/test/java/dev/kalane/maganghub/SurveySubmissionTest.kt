package dev.kalane.maganghub

import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SurveySubmissionTest {
    private class Transport : AttendanceTransport {
        val requests = java.util.Collections.synchronizedList(mutableListOf<AttendanceRequest>())
        var completed = false
        var finish = true
        var timeout = false
        var failReadback = false
        var version: Any = 19
        var schema = JSONObject("""{"elements":[{"type":"text","name":"note","isRequired":true}]}""")
        var entered: CountDownLatch? = null
        var release: CountDownLatch? = null
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            requests += request
            if (request.method == "PUT") {
                entered?.countDown(); release?.await(5, TimeUnit.SECONDS)
                if (finish) completed = true
                if (timeout) throw AttendanceTransportException(true)
                return AttendanceResponse(200, "{\"data\":null}")
            }
            if (request.path == "/users/me") return AttendanceResponse(200, """{"data":{"id":"synthetic-participant","user_type":"peserta"}}""")
            if (request.path == "/surveys") {
                if (failReadback && requests.any { it.method == "PUT" }) throw AttendanceTransportException(false)
                return AttendanceResponse(200, JSONObject().put("data", JSONArray().put(JSONObject().put("id", "list-fixture")
                    .put("state", if (completed) "COMPLETED" else "AVAILABLE"))).toString())
            }
            if (request.path == "/surveys/list-fixture") return AttendanceResponse(200, JSONObject().put("data", JSONObject()
                .put("id", "detail-fixture").put("version_id", version).put("schema", schema)).toString())
            return AttendanceResponse(404, "{}")
        }
    }
    private fun repository(t: AttendanceTransport): Any = Class.forName("dev.kalane.maganghub.SurveyRepository")
        .getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(t)
    private fun ready(t: Transport): Any = repository(t).also {
        it.javaClass.getMethod("load").invoke(it)
        it.javaClass.getMethod("detail", Any::class.java).invoke(it, "list-fixture")
    }
    private fun submit(r: Any, data: String = "{\"note\":\"Synthetic only\"}", confirmed: Boolean = true): Any {
        val method = r.javaClass.methods.firstOrNull { it.name == "submit" && it.parameterCount == 2 }
        assertNotNull("Submit eksplisit belum diimplementasikan", method)
        return method!!.invoke(r, JSONObject(data), confirmed)
    }
    private fun status(result: Any) = result.javaClass.getMethod("getStatus").invoke(result) as String
    @Test fun explicitPutUsesDetailIdOriginalScalarVersionExactBodyThenCompletedReadback() {
        val t = Transport(); val r = ready(t)
        assertEquals("COMPLETED", status(submit(r)))
        val put = t.requests.single { it.method == "PUT" }
        assertEquals("/surveys/detail-fixture/response", put.path)
        assertEquals(setOf("version_id", "answers"), put.body!!.keys().asSequence().toSet())
        assertEquals(19, put.body.get("version_id"))
        assertEquals("Synthetic only", put.body.getJSONObject("answers").get("note"))
        assertEquals("/surveys", t.requests.last().path)
        assertEquals("COMPLETED", status(submit(r)))
        assertEquals(1, t.requests.count { it.method == "PUT" })
    }
    @Test fun noConfirmationRequiredMissingUnsupportedSchemaOrChangedVersionNeverDispatches() {
        val t = Transport(); val r = ready(t)
        submit(r, confirmed = false); submit(r, "{}")
        assertEquals(0, t.requests.count { it.method == "PUT" })
        t.version = 20; submit(r)
        assertEquals(0, t.requests.count { it.method == "PUT" })
        val bad = Transport().apply { schema = JSONObject("""{"elements":[{"type":"file","name":"upload"}]}""") }
        submit(ready(bad))
        assertEquals(0, bad.requests.count { it.method == "PUT" })
    }
    @Test fun lostResponseReadbackCanConfirmButUnavailableReadbackNeverEnablesBlindRetry() {
        val committed = Transport().apply { timeout = true }
        assertEquals("COMPLETED", status(submit(ready(committed))))
        val t = Transport().apply { timeout = true; finish = false }
        val r = ready(t)
        assertEquals("UNCERTAIN", status(submit(r)))
        assertEquals("UNCERTAIN", status(submit(r)))
        val recreated = ready(t)
        assertEquals("UNCERTAIN", status(submit(recreated)))
        assertEquals(1, t.requests.count { it.method == "PUT" })
    }
    @Test fun successfulPutWithFailedOrAvailableReadbackIsNotCompletedAndNeverPutAgain() {
        for (t in listOf(Transport().apply { failReadback = true }, Transport().apply { finish = false })) {
            val r = ready(t)
            assertEquals("UNCERTAIN", status(submit(r)))
            submit(r)
            assertEquals(1, t.requests.count { it.method == "PUT" })
        }
    }
    @Test fun uncertainMarkerCannotBeBypassedByNewSessionGenerationForSameVerifiedAccount() {
        val t = Transport().apply { timeout = true; finish = false }
        val first = ready(t)
        assertEquals("UNCERTAIN", status(submit(first)))
        val second = ready(t)
        val api = second.javaClass.getDeclaredField("api").apply { isAccessible = true }.get(second)
        api.javaClass.getDeclaredField("sessionVersion").apply { isAccessible = true }.setLong(api, 99L)
        assertEquals("UNCERTAIN", status(submit(second)))
        assertEquals("New login must not allow another PUT", 1, t.requests.count { it.method == "PUT" })
    }
    @Test fun concurrentRecreatedRepositoryCannotDoubleSubmitSameSessionSchedule() {
        val t = Transport().apply { entered = CountDownLatch(1); release = CountDownLatch(1) }
        val first = ready(t); val second = ready(t)
        var result: Any? = null
        val thread = Thread { result = submit(first) }; thread.start()
        assertTrue(t.entered!!.await(3, TimeUnit.SECONDS))
        assertEquals("SENDING", status(submit(second)))
        t.release!!.countDown(); thread.join(6000)
        assertEquals("COMPLETED", status(result!!))
        assertEquals(1, t.requests.count { it.method == "PUT" })
    }
}

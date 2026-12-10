package dev.kalane.maganghub

import java.lang.reflect.Proxy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Injected transport only; no credentials, live login, or live mutation. */
class AttendanceRepositoryTest {
    private class FakeTransport(val bodies: MutableMap<String, Pair<Int, String>>) {
        val timeoutPaths = mutableSetOf<String>()
        val requests = mutableListOf<RecordedRequest>()

        fun proxy(): Any {
            val type = Class.forName("dev.kalane.maganghub.AttendanceTransport")
            return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
                if (method.name != "execute") return@newProxyInstance null
                val request = args!![0]
                val path = request.javaClass.getMethod("getPath").invoke(request) as String
                val verb = request.javaClass.getMethod("getMethod").invoke(request) as String
                @Suppress("UNCHECKED_CAST")
                val query = request.javaClass.getMethod("getQuery").invoke(request) as Map<String, String>
                requests += RecordedRequest(path, verb, query)
                if (path in timeoutPaths) {
                    val exception = Class.forName("dev.kalane.maganghub.AttendanceTransportException")
                        .getConstructor(Boolean::class.javaPrimitiveType, Throwable::class.java)
                        .newInstance(true, null) as Throwable
                    throw exception
                }
                val (status, body) = bodies[path] ?: (404 to "{}")
                Class.forName("dev.kalane.maganghub.AttendanceResponse")
                    .getConstructor(Int::class.javaPrimitiveType, String::class.java, Boolean::class.javaPrimitiveType)
                    .newInstance(status, body, false)
            }
        }
    }

    private data class RecordedRequest(val path: String, val method: String, val query: Map<String, String>)

    private fun repository(transport: FakeTransport): Any {
        val transportType = try { Class.forName("dev.kalane.maganghub.AttendanceTransport") }
        catch (_: ClassNotFoundException) { fail("AttendanceTransport is not implemented"); error("unreachable") }
        val type = try { Class.forName("dev.kalane.maganghub.AttendanceRepository") }
        catch (_: ClassNotFoundException) { fail("AttendanceRepository is not implemented"); error("unreachable") }
        return type.getDeclaredConstructor(transportType).newInstance(transport.proxy())
    }

    private fun load(repo: Any, date: String? = "2026-12-10"): Any =
        repo.javaClass.getMethod("load", String::class.java).invoke(repo, date)

    private fun result(repo: Any, snapshot: Any, input: Any): Any = repo.javaClass.getMethod(
        "submit", snapshot.javaClass, input.javaClass
    ).invoke(repo, snapshot, input)

    private fun model(name: String, vararg args: Any?): Any {
        val type = try { Class.forName("dev.kalane.maganghub.$name") }
        catch (_: ClassNotFoundException) { fail("$name is not implemented"); error("unreachable") }
        return type.constructors.singleOrNull { it.parameterCount == args.size && !it.isSynthetic }
            ?.newInstance(*args) ?: error("$name constructor missing")
    }

    @Test fun loadUsesOwnProfileIdAndNeverCallerParticipantId() {
        val transport = seededTransport()
        load(repository(transport))
        val scoped = transport.requests.filter { it.path == "/attendances" || it.path == "/daily-logs" }
        assertEquals(2, scoped.size)
        assertTrue(scoped.all { it.query["participant_id"] == "participant-own" })
        assertTrue(scoped.all { it.query["limit"] == "100" })
    }

    @Test fun loadFailsClosedWhenProfileOrSurveyRequestFails() {
        val transport = FakeTransport(mutableMapOf("/users/me" to (500 to "{}"), "/surveys" to (503 to "{}")))
        val snapshot = load(repository(transport))
        assertFalse(snapshot.javaClass.getMethod("getEditable").invoke(snapshot) as Boolean)
        assertTrue((snapshot.javaClass.getMethod("getBlockReason").invoke(snapshot) as String).isNotBlank())
    }

    @Test fun submitNeverRetriesMutationAndReportsTimeoutUncertain() {
        val transport = seededTransport()
        transport.timeoutPaths += "/attendances/with-daily-log"
        val result = result(repository(transport), testSnapshot(), testInput())
        assertFalse(result.javaClass.getMethod("getConfirmed").invoke(result) as Boolean)
        assertTrue(result.javaClass.getMethod("getUncertain").invoke(result) as Boolean)
        assertEquals(1, transport.requests.count { it.method != "GET" })
    }

    @Test fun submitRejectsUnconfirmedInputBeforeNetwork() {
        val transport = FakeTransport(mutableMapOf())
        val result = result(repository(transport), testSnapshot(), testInput(false))
        assertFalse(result.javaClass.getMethod("getConfirmed").invoke(result) as Boolean)
        assertFalse(result.javaClass.getMethod("getUncertain").invoke(result) as Boolean)
        assertTrue(transport.requests.isEmpty())
    }

    @Test fun freshReadFailurePreventsMutation() {
        val transport = seededTransport()
        transport.bodies["/users/me"] = 503 to "{}"
        val result = result(repository(transport), testSnapshot(), testInput())
        assertFalse(result.javaClass.getMethod("getConfirmed").invoke(result) as Boolean)
        assertFalse(transport.requests.any { it.method != "GET" })
    }

    private fun seededTransport(): FakeTransport {
        val profile = JSONObject().put("id", "participant-own").put("user_type", "peserta")
            .put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31")
            .put("participant_status", JSONObject().put("active_internship", true))
        return FakeTransport(mutableMapOf(
            "/users/me" to (200 to JSONObject().put("data", profile).toString()),
            "/system/time" to (200 to "{\"data\":{\"datetime\":\"2026-12-10T08:00:00Z\",\"timezone\":\"Asia/Jakarta\"}}"),
            "/users/me/home" to (200 to "{\"data\":{\"date\":\"2026-12-10\",\"is_holiday\":false,\"is_scheduled_off_day\":false}}"),
            "/surveys" to (200 to "{\"data\":[]}"),
            "/attendances" to (200 to "{\"data\":[]}"),
            "/daily-logs" to (200 to "{\"data\":[]}")
        ))
    }

    private fun testSnapshot() = model(
        "AttendanceSnapshot", "2026-12-10", JSONObject().put("id", "participant-own")
            .put("user_type", "peserta").put("internship_start_date", "2026-12-01")
            .put("internship_end_date", "2026-12-31")
            .put("participant_status", JSONObject().put("active_internship", true)),
        null, null, null, false, true, "", 0L
    )

    private fun testInput(confirmed: Boolean = true) = model(
        "AttendanceInput", "PRESENT", "a".repeat(100), "b".repeat(100), "c".repeat(100),
        "", confirmed, -6.2, 106.8, 1_000L
    )
}

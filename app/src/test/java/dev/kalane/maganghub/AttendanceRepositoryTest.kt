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
        val requests = java.util.Collections.synchronizedList(mutableListOf<RecordedRequest>())
        var onRequest: ((RecordedRequest) -> Unit)? = null

        fun proxy(): Any {
            val type = Class.forName("dev.kalane.maganghub.AttendanceTransport")
            return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
                if (method.name != "execute") return@newProxyInstance null
                val request = args!![0]
                val path = request.javaClass.getMethod("getPath").invoke(request) as String
                val verb = request.javaClass.getMethod("getMethod").invoke(request) as String
                @Suppress("UNCHECKED_CAST")
                val query = request.javaClass.getMethod("getQuery").invoke(request) as Map<String, String>
                val recorded = RecordedRequest(path, verb, query)
                requests += recorded
                onRequest?.invoke(recorded)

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

    @Test fun emptyVerifiedTodayOpensWithoutAssumingNetworkFailureMeansEmpty() {
        val transport = seededTransport()
        val profile = JSONObject(transport.bodies.getValue("/users/me").second).getJSONObject("data")
            .put("internship_start_date", "2026-12-01T00:00:00.000Z")
            .put("internship_end_date", "2026-12-31T00:00:00+00:00")
        profile.remove("participant_status")
        transport.bodies["/users/me"] = 200 to JSONObject().put("data", profile).toString()
        val snapshot = load(repository(transport))
        assertTrue(snapshot.javaClass.getMethod("getEditable").invoke(snapshot) as Boolean)
        assertEquals("", snapshot.javaClass.getMethod("getBlockReason").invoke(snapshot))
        assertFalse(transport.requests.any { it.method != "GET" })
    }

    @Test fun formAndHistoryLoadWhenOfficialTimeHasNoTimezone() {
        val transport = seededTransport()
        transport.bodies["/system/time"] = 200 to "{\"data\":{\"datetime\":\"2026-12-10T08:00:00.292112881Z\"}}"
        val snapshot = load(repository(transport), null)
        assertEquals("", snapshot.javaClass.getMethod("getBlockReason").invoke(snapshot))
        assertEquals("2026-12-10", snapshot.javaClass.getMethod("getDate").invoke(snapshot))
        assertTrue(snapshot.javaClass.getMethod("getEditable").invoke(snapshot) as Boolean)
        val repo = repository(transport)
        val history = repo.javaClass.methods.first { it.name == "historySnapshot" && it.parameterCount == 1 }.invoke(repo, null)
        assertEquals("2026-12-10", history.javaClass.getMethod("getToday").invoke(history))
        assertFalse(transport.requests.any { it.method != "GET" })
    }

    @Test fun submittedTodayKeepsItsTextAndExplainsReadOnlyInsteadOfShowingGenericError() {
        val transport = seededTransport()
        transport.bodies["/users/me/home"] = 200 to """{"data":{"date":"2026-12-10","has_attendance":true,"is_holiday":false,"is_scheduled_off_day":false}}"""
        transport.bodies["/attendances"] = 200 to """{"data":[{"id":"attendance-own","participant_id":"participant-own","date":"2026-12-10","status":"PRESENT"}]}"""
        transport.bodies["/daily-logs"] = 200 to """{"data":[{"id":"log-own","participant_id":"participant-own","date":"2026-12-10","state":"SUBMITTED","activity_log":"Aktivitas asli dari API","lesson_learned":"Pembelajaran asli","obstacles":"Kendala asli"}]}"""
        val snapshot = load(repository(transport))
        assertFalse(snapshot.javaClass.getMethod("getEditable").invoke(snapshot) as Boolean)
        val log = snapshot.javaClass.getMethod("getLog").invoke(snapshot) as JSONObject
        assertEquals("Aktivitas asli dari API", log.getString("activity_log"))
        val reason = snapshot.javaClass.getMethod("getBlockReason").invoke(snapshot) as String
        assertTrue("Existing submitted report needs an explicit read-only reason", reason.contains("sudah dikirim"))
        assertFalse(transport.requests.any { it.method != "GET" })
    }

    @Test fun historyReadsInternshipPeriodAndPreservesAttendanceApprovalSeparately() {
        val transport = seededTransport()
        val profile = JSONObject(transport.bodies.getValue("/users/me").second).getJSONObject("data")
            .put("internship_start_date", "2026-11-16T00:00:00Z")
            .put("internship_end_date", "2027-02-15T00:00:00Z")
        transport.bodies["/users/me"] = 200 to JSONObject().put("data", profile).toString()
        transport.bodies["/attendances"] = 200 to """{"data":[{"id":"a-own","participant_id":"participant-own","date":"2026-11-17","status":"PRESENT","approval_status":"SUBMITTED"}]}"""
        val repo = repository(transport)
        val method = repo.javaClass.methods.firstOrNull { it.name == "historySnapshot" && it.parameterCount == 1 }
        assertTrue("Period-backed history is missing", method != null)
        val snapshot = method!!.invoke(repo, null)
        val request = transport.requests.first { it.path == "/attendances" }
        assertEquals("2026-11-16", request.query["start_date"])
        assertEquals("2026-12-15", request.query["end_date"])
        val days = snapshot.javaClass.getMethod("getDays").invoke(snapshot) as List<*>
        val day = days.single()!!
        assertEquals("SUBMITTED", day.javaClass.getMethod("getApprovalStatus").invoke(day))
        assertEquals("", day.javaClass.getMethod("getLogState").invoke(day))
        assertFalse(transport.requests.any { it.method != "GET" })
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
        transport.bodies["/attendances/with-daily-log"] = 599 to "timeout"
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

    @Test fun malformedSurveyAndHomeFailClosed() {
        for (path in listOf("/surveys", "/users/me/home")) {
            val transport = seededTransport()
            transport.bodies[path] = 200 to if (path == "/surveys") "{\"data\":[{\"type\":\"PARTICIPANT_END_OF_PROGRAM\",\"blocks_attendance\":1}]}" else "{\"data\":{\"date\":\"2026-12-10\",\"is_holiday\":false,\"is_scheduled_off_day\":false}}"
            assertFalse(load(repository(transport)).javaClass.getMethod("getEditable").invoke(load(repository(transport))) as Boolean)
        }
    }

    @Test fun crossAccountRecordAndPartialPaginationFailClosed() {
        for (body in listOf(
            "{\"data\":[{\"date\":\"2026-12-10\",\"status\":\"ABSENT\",\"participant_id\":\"other\"}]}",
            "{\"data\":[],\"page\":1,\"page_size\":20,\"total\":40}"
        )) {
            val transport = seededTransport()
            transport.bodies["/attendances"] = 200 to body
            val snapshot = load(repository(transport))
            assertFalse(snapshot.javaClass.getMethod("getEditable").invoke(snapshot) as Boolean)
        }
    }

    @Test fun officialNationalHolidayBlocksCreation() {
        val transport = seededTransport()
        transport.bodies["/holidays"] = 200 to "{\"data\":[{\"date\":\"2026-12-10\",\"scope\":\"NATIONAL\",\"type\":\"NATIONAL\"}],\"total\":1,\"page\":1,\"page_size\":100}"
        val snapshot = load(repository(transport))
        assertFalse(snapshot.javaClass.getMethod("getEditable").invoke(snapshot) as Boolean)
    }

    @Test fun concurrentActivitiesPermitOnlyOneMutation() {
        val transport = seededTransport()
        transport.bodies["/attendances/with-daily-log"] = 599 to "timeout"
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        transport.onRequest = { if (it.method != "GET") { entered.countDown(); release.await(5, java.util.concurrent.TimeUnit.SECONDS) } }
        val pool = java.util.concurrent.Executors.newSingleThreadExecutor()
        try {
            val first = pool.submit<Any> { result(repository(transport), testSnapshot(), testInput()) }
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            val second = result(repository(transport), testSnapshot(), testInput())
            assertFalse(second.javaClass.getMethod("getConfirmed").invoke(second) as Boolean)
            assertEquals(1, transport.requests.count { it.method != "GET" })
            release.countDown()
            first.get(5, java.util.concurrent.TimeUnit.SECONDS)
        } finally { release.countDown(); pool.shutdownNow() }
    }

    private fun seededTransport(): FakeTransport {
        val profile = JSONObject().put("id", "participant-own").put("user_type", "peserta")
            .put("internship_location_province_code", "33")
            .put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31")
            .put("participant_status", JSONObject().put("active_internship", true))
        return FakeTransport(mutableMapOf(
            "/users/me" to (200 to JSONObject().put("data", profile).toString()),
            "/system/time" to (200 to "{\"data\":{\"datetime\":\"2026-12-10T08:00:00Z\",\"timezone\":\"Asia/Jakarta\"}}"),
            "/users/me/home" to (200 to "{\"data\":{\"date\":\"2026-12-10\",\"has_attendance\":false,\"is_holiday\":false,\"is_scheduled_off_day\":false}}"),
            "/surveys" to (200 to "{\"data\":[]}"),
            "/holidays" to (200 to "{\"data\":[],\"total\":0,\"page\":1,\"page_size\":100}"),
            "/attendances" to (200 to "{\"data\":[]}"),
            "/daily-logs" to (200 to "{\"data\":[]}")
        ))
    }

    private fun testSnapshot() = model(
        "AttendanceSnapshot", "2026-12-10", JSONObject().put("id", "participant-own")
            .put("user_type", "peserta").put("internship_start_date", "2026-12-01")
            .put("internship_location_province_code", "33")
            .put("internship_end_date", "2026-12-31")
            .put("participant_status", JSONObject().put("active_internship", true)),
        null, null, null, false, true, "", 0L
    )

    private fun testInput(confirmed: Boolean = true) = model(
        "AttendanceInput", "PRESENT", "a".repeat(100), "b".repeat(100), "c".repeat(100),
        "", confirmed, -6.2, 106.8, 1_000L
    )
}

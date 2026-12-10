package dev.kalane.maganghub

import java.lang.reflect.InvocationTargetException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Synthetic transport only. Reflection keeps the missing-feature RED a domain assertion. */
class AllowanceRepositoryTest {
    private class Transport : AttendanceTransport {
        val requests = mutableListOf<AttendanceRequest>()
        var profile = profile()
        var pages = mutableListOf(JSONObject().put("data", JSONArray()).put("total", 0))
        var detail = JSONObject().put("data", JSONObject().put("id", "claim-fixture"))
        var readiness = JSONObject().put("data", JSONObject().put("ready", false).put("blockers", JSONArray()))
        var status = 200
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            requests += request
            val body = when (request.path) {
                "/users/me" -> JSONObject().put("data", profile)
                "/payment/claims" -> pages.getOrElse((request.query["page"]?.toInt() ?: 1) - 1) { JSONObject() }
                "/payment/claims/readiness" -> readiness
                "/payment/claims/claim-fixture" -> detail
                else -> throw AssertionError("Forbidden request: ${request.path}")
            }
            return AttendanceResponse(if (request.path == "/users/me") 200 else status, body.toString())
        }
    }
    private fun repository(t: Transport): Any {
        val type = try { Class.forName("dev.kalane.maganghub.AllowanceRepository") }
        catch (_: ClassNotFoundException) { fail("Uang Saku peserta native belum diimplementasikan"); error("unreachable") }
        return type.getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(t)
    }
    private fun load(t: Transport, start: String? = "2030-01-31", today: String = "2030-03-01"): Any =
        repository(t).javaClass.getMethod("load", String::class.java, String::class.java).invoke(repository(t), start, today)
    private fun get(o: Any, key: String): Any? = o.javaClass.getMethod("get$key").invoke(o)
    private fun text(o: Any): String = get(o, "Message").toString() + (get(o, "Rows") as List<*>).joinToString { row ->
        get(row!!, "Title").toString() + " " + get(row, "Detail")
    }
    private fun rejects(t: Transport, start: String? = "2030-01-31") {
        try { load(t, start); fail("Unverifiable own allowance must fail closed") }
        catch (e: InvocationTargetException) { assertTrue(e.cause.toString(), e.cause is AttendanceRepositoryException) }
        assertTrue(t.requests.all { it.method == "GET" && it.body == null })
    }

    @Test fun ownProfileDeterminesReadinessIdentityAndExactParticipantQueries() {
        val t = Transport()
        val s = load(t)
        assertEquals(listOf("/users/me", "/payment/claims", "/payment/claims/readiness"), t.requests.map { it.path })
        assertEquals(mapOf("period_start" to "2030-01-31"), t.requests[1].query)
        assertEquals(mapOf("participant_id" to "participant-fixture", "schedule_id" to "schedule-fixture", "period_start" to "2030-01-31"), t.requests[2].query)
        assertEquals("participant-fixture", get(s, "ParticipantId"))
        assertEquals(0L, get(s, "SessionVersion"))
        assertTrue(t.requests.all { it.method == "GET" && it.body == null })
        assertTrue(text(s).contains("Mentor"))
    }

    companion object {
        private fun profile() = JSONObject().put("id", "participant-fixture").put("user_type", "peserta")
            .put("internship_batch_id", "schedule-fixture").put("schedule_id", "ignored-schedule")
            .put("internship_start_date", "2030-01-31").put("internship_end_date", "2030-04-02")
    }
}

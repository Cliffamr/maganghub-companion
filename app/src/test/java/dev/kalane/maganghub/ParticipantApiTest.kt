package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ParticipantApiTest {
    private class Transport : AttendanceTransport {
        val requests = mutableListOf<AttendanceRequest>()
        var id: Any = "fixture-own"
        var pages = listOf(JSONObject().put("data", JSONArray()))
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            requests += request
            if (request.path == "/users/me") return AttendanceResponse(200,
                JSONObject().put("data", JSONObject().put("id", id).put("user_type", "peserta")).toString())
            val index = request.query.getValue("page").toInt() - 1
            return AttendanceResponse(200, pages.getOrElse(index) { JSONObject().put("data", JSONArray()) }.toString())
        }
    }
    @Test fun boundedIntegralNumericProfileIdRemainsNumericInProfileAndUsableInQuery() {
        val transport = Transport().apply { id = 17 }
        val api = ParticipantApi(null, transport)
        assertEquals(17, api.profile.get("id"))
        assertEquals("17", api.participantId)
    }
    @Test fun explicitNullNextPageEndsAFullPageWithoutRequestingAnotherPage() {
        for (nested in listOf(false, true)) {
            val first = JSONObject().put("data", JSONArray((1..20).map { JSONObject().put("id", "row-$it") }))
            val meta = JSONObject().put("page", 1).put("page_size", 20).put("next_page", JSONObject.NULL)
            if (nested) first.put("pagination", meta) else meta.keys().forEach { first.put(it, meta.get(it)) }
            val transport = Transport().apply { pages = listOf(first) }
            assertEquals(20, ParticipantApi(null, transport).list("/monthly-reports").size)
            assertEquals(1, transport.requests.size)
        }
    }
    @Test fun duplicateIdsAndIdenticalPagesCannotCountTowardDeclaredCompleteness() {
        for (hasId in listOf(true, false)) {
            val row = JSONObject().put("year_month", "2028-01").apply { if (hasId) put("id", "report-a") }
            val transport = Transport().apply { pages = (1..2).map { page ->
                JSONObject().put("data", JSONArray().put(JSONObject(row.toString())))
                    .put("page", page).put("page_size", 1).put("total", 2)
            } }
            try { ParticipantApi(null, transport).list("/monthly-reports"); fail("Repeated record is not a complete second page") }
            catch (_: AttendanceRepositoryException) { }
        }
    }
    @Test fun nullNextPageCannotContradictDeclaredTotalOrContinuation() {
        for (more in listOf(JSONObject().put("total", 2), JSONObject().put("has_more", true))) {
            val first = JSONObject().put("data", JSONArray().put(JSONObject().put("id", "row-a")))
                .put("page_size", 1).put("next_page", JSONObject.NULL)
            more.keys().forEach { first.put(it, more.get(it)) }
            val transport = Transport().apply { pages = listOf(first, JSONObject().put("data", JSONArray().put(JSONObject().put("id", "row-b"))).put("page", 2).put("page_size", 1).put("total", 2)) }
            try { ParticipantApi(null, transport).list("/monthly-reports"); fail("Terminal metadata contradicts continuation") }
            catch (_: AttendanceRepositoryException) { }
        }
    }
}

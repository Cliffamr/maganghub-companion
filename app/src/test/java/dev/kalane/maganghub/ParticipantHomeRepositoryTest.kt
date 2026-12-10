package dev.kalane.maganghub

import java.lang.reflect.InvocationTargetException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ParticipantHomeRepositoryTest {
    private class Transport : AttendanceTransport {
        val requests = mutableListOf<AttendanceRequest>()
        var home = JSONObject().put("date", "2028-01-10").put("has_attendance", false)
            .put("is_scheduled_off_day", false).put("is_holiday", false)
        var warnings = JSONArray()
        var warningStatus = 200
        var warningMetadata: JSONObject? = null
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            requests += request
            return when (request.path) {
                "/users/me" -> AttendanceResponse(200, JSONObject().put("data", JSONObject()
                    .put("id", "fixture-own").put("user_type", "peserta").put("name", "Peserta Sintetis")
                    .put("internship_start_date", "2028-01-01").put("internship_end_date", "2028-01-31")
                    .put("internship_location_province_code", "33")
                    .put("supervision", JSONObject().put("under_supervision", true))).toString())
                "/users/me/home" -> AttendanceResponse(200, JSONObject().put("data", home).toString())
                "/participant-absence-warnings/me" -> AttendanceResponse(warningStatus, (warningMetadata ?: JSONObject().put("data", warnings)).toString())
                else -> AttendanceResponse(404, "{}")
            }
        }
    }
    private fun repository(t: Transport): Any {
        val type = try { Class.forName("dev.kalane.maganghub.ParticipantHomeRepository") }
        catch (_: ClassNotFoundException) { fail("ParticipantHomeRepository belum diimplementasikan"); error("unreachable") }
        return type.getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(t)
    }
    private fun load(r: Any): Any = r.javaClass.getMethod("load").invoke(r)
    private fun value(r: Any, key: String): Any? = r.javaClass.getMethod("get$key").invoke(r)
    @Suppress("UNCHECKED_CAST") private fun warnings(r: Any) = value(r, "Warnings") as List<Any>
    private fun warning(id: String, rule: String = "CONSECUTIVE_ABSENCE", start: String = "2028-01-01", end: String = "2028-01-31") =
        JSONObject().put("id", id).put("rule", rule).put("period_start", start).put("period_end", end).put("absent_days", 3)

    @Test fun homeChecksSurveyAndOwnActivityRatherThanLeavingBlockedParticipantWithoutCta() {
        val t = Transport()
        load(repository(t))
        assertTrue("Home must read official survey gate for native SurveyActivity CTA", t.requests.any { it.path == "/surveys" })
        assertTrue("Home must read own revision/pending activity", t.requests.any { it.path == "/attendances" && it.query["participant_id"] == "fixture-own" })
    }

    @Test fun ownWarningsUseOfficialDateAndRespectKnownRulePeriod() {
        val t = Transport().apply { warnings = JSONArray(listOf(warning("current"),
            warning("old", start = "2027-12-01", end = "2027-12-31"), warning("future-rule", rule = "UNKNOWN"))) }
        val data = load(repository(t))
        assertEquals("2028-01-10", value(data, "Date"))
        assertEquals("fixture-own", value(data, "AccountId"))
        assertEquals(true, value(data, "UnderSupervision"))
        assertEquals(1, warnings(data).size)
        assertEquals("current", value(warnings(data).single(), "Id"))
        assertEquals(listOf("/users/me", "/users/me/home", "/participant-absence-warnings/me"), t.requests.map { it.path })
        assertTrue(t.requests.all { it.method == "GET" && it.body == null })
        assertFalse(t.requests.any { it.path.startsWith("/participants/") })
    }

    @Test fun firstWarningPerKnownRuleMatchesOriginalOrdering() {
        val t = Transport().apply { warnings = JSONArray(listOf(warning("monthly", "MONTHLY_ABSENCE"), warning("first"), warning("second"))) }
        val data = load(repository(t))
        assertEquals(listOf("first", "monthly"), warnings(data).map { value(it, "Id") })
    }

    @Test fun failedWarningReadRemainsUnknownInsteadOfSayingNoWarnings() {
        val t = Transport().apply { warningStatus = 503 }
        val data = load(repository(t))
        assertFalse(value(data, "WarningsKnown") as Boolean)
        assertTrue(warnings(data).isEmpty())
    }

    @Test fun malformedOfficialDateOrFlagsCannotInventHomeEligibility() {
        for (key in listOf("date", "has_attendance", "is_scheduled_off_day", "is_holiday")) {
            val t = Transport().apply { home.remove(key) }
            val r = repository(t)
            try { load(r); fail("Missing official home field must be rejected: $key") }
            catch (e: InvocationTargetException) { assertTrue(e.cause is AttendanceRepositoryException) }
        }
    }

    @Test fun partialWarningMetadataDoesNotBecomeVerifiedEmpty() {
        for (metadata in listOf(
            JSONObject().put("data", JSONArray()).put("total", 1).put("has_more", true),
            JSONObject().put("data", JSONArray()).put("pagination", JSONObject().put("total", 2).put("next_page", 2)),
            JSONObject().put("data", JSONArray()).put("total", "one")
        )) {
            val data = load(repository(Transport().apply { warningMetadata = metadata }))
            assertFalse("A truncated or malformed warning list is unknown", value(data, "WarningsKnown") as Boolean)
        }
    }

    @Test fun malformedWarningCannotBePresentedAsVerifiedEmpty() {
        val t = Transport().apply { warnings = JSONArray(listOf(warning("bad").put("absent_days", "three"))) }
        val data = load(repository(t))
        assertFalse(value(data, "WarningsKnown") as Boolean)
    }
}

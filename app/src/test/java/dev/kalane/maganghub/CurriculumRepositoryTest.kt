package dev.kalane.maganghub

import java.lang.reflect.InvocationTargetException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Entirely synthetic; transport never contacts the official API. */
class CurriculumRepositoryTest {
    private class Transport : AttendanceTransport {
        val requests = mutableListOf<AttendanceRequest>()
        var profile = JSONObject("""{"id":"synthetic-own","user_type":"peserta","internship_start_date":"2028-01-31","internship_end_date":"2028-04-02"}""")
        var response = """{"data":{"curriculum":{"materials":[{"id":"synthetic-material","subject":"<b>Dokumentasi sintetis</b>","type":" practical ","month":0,"duration_days_min":3,"duration_days_max":5}]},"learning_focus":{"content":"Fokus sintetis"},"monthly_report_state":"DRAFT"}}"""
        var status = 200
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            requests += request
            return if (request.path == "/users/me") AttendanceResponse(200, JSONObject().put("data", profile).toString())
            else AttendanceResponse(status, response)
        }
    }
    private fun repository(t: Transport): Any {
        val type = try { Class.forName("dev.kalane.maganghub.CurriculumRepository") }
        catch (_: ClassNotFoundException) { fail("CurriculumRepository native belum diimplementasikan"); error("unreachable") }
        return type.getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(t)
    }
    private fun load(t: Transport, period: String? = null): Any = repository(t).javaClass.getMethod("load", String::class.java).invoke(repository(t), period)
    private fun value(o: Any, name: String): Any? = o.javaClass.getMethod("get$name").invoke(o)
    private fun rejected(t: Transport) {
        try { load(t); fail("Respons invalid/otorisasi tidak boleh menjadi data kosong") }
        catch (e: InvocationTargetException) { assertTrue(e.cause is AttendanceRepositoryException) }
    }
    @Test fun ownIdentityDatePathReadonlyAndSnapshotVersion() {
        val t = Transport(); val result = load(t, "2")
        assertEquals(listOf("/users/me", "/participants/synthetic-own/periods/2028-02-29/curriculum"), t.requests.map { it.path })
        assertTrue(t.requests.all { it.method == "GET" && it.query.isEmpty() && it.body == null })
        assertEquals(0L, value(result, "SessionVersion"))
        assertEquals(1, value(result, "SelectedIndex"))
        assertEquals("READY", value(result, "State"))
        assertEquals("Fokus sintetis", value(result, "Focus"))
        val row = (value(result, "Materials") as List<*>).single()!!
        assertEquals("<b>Dokumentasi sintetis</b>", value(row, "Subject"))
        assertEquals("Praktik", value(row, "TypeLabel"))
        assertEquals("Semua periode", value(row, "MonthLabel"))
        assertEquals("3–5 hari", value(row, "DurationLabel"))
    }
    @Test fun leapAnchorInclusivePartialAndInvalidOneBasedPeriodFallback() {
        for (period in listOf(null, "0", "-1", "1.5", "99", "bad")) {
            val result = load(Transport(), period)
            assertEquals(0, value(result, "SelectedIndex")) // No verified server date: explicit first, not device time.
            assertEquals(listOf(AttendancePeriod("2028-01-31", "2028-02-28"), AttendancePeriod("2028-02-29", "2028-03-30"), AttendancePeriod("2028-03-31", "2028-04-02")), value(result, "Periods"))
        }
    }
    @Test fun missingInvalidOrReversedDatesNeverRequestCurriculum() {
        for ((start, end) in listOf("" to "", "2028-02-30" to "2028-03-31", "2028-04-02" to "2028-01-31")) {
            val t = Transport().apply { profile.put("internship_start_date", start).put("internship_end_date", end) }
            assertEquals("NO_PERIOD", value(load(t), "State")); assertEquals(1, t.requests.size)
        }
    }
    @Test fun successfulEmptyAnd404AreDifferentStates() {
        val t = Transport().apply { response = """{"data":{"curriculum":{"materials":[]},"learning_focus":null}}""" }
        assertEquals("EMPTY", value(load(t), "State"))
        t.status = 404; assertEquals("NOT_AVAILABLE", value(load(t), "State"))
    }
    @Test fun malformedMaterialsAndOptionalFocusFailClosed() {
        for (raw in listOf("{}", """{"data":null}""", """{"data":{"curriculum":{"materials":{}}}}""", """{"data":{"curriculum":{"materials":[{}]}}}""", """{"data":{"curriculum":{"materials":[]},"learning_focus":"wrong"}}""")) rejected(Transport().apply { response = raw })
    }
    @Test fun aliasesUnknownTypesSingleDurationAndNumericMaterialId() {
        for ((type, label) in listOf(" theory " to "Teori", "teori" to "Teori", "practice" to "Praktik", "praktik" to "Praktik", "Lain" to "Lain")) {
            val t = Transport().apply { response = JSONObject(response).apply { getJSONObject("data").getJSONObject("curriculum").getJSONArray("materials").getJSONObject(0).put("id", 7).put("type", type).put("month", 2).put("duration_days_max", 3) }.toString() }
            val row = (value(load(t), "Materials") as List<*>).single()!!
            assertEquals(label, value(row, "TypeLabel")); assertEquals("Bulan ke-2", value(row, "MonthLabel")); assertEquals("3 hari", value(row, "DurationLabel"))
        }
    }
    @Test fun verifiedClockSelectsBeforeDuringAfterAndExplicitPeriodWins() {
        val type = try { Class.forName("dev.kalane.maganghub.CurriculumPeriods") }
        catch (_: ClassNotFoundException) { fail("CurriculumPeriods native belum diimplementasikan"); error("unreachable") }
        val target = type.getField("INSTANCE").get(null)
        val method = type.getMethod("index", List::class.java, String::class.java, String::class.java)
        val periods = listOf(AttendancePeriod("2028-01-31", "2028-02-28"), AttendancePeriod("2028-02-29", "2028-03-30"), AttendancePeriod("2028-03-31", "2028-04-02"))
        for ((date, index) in listOf("2028-01-01" to 0, "2028-02-29" to 1, "2028-04-03" to 2)) assertEquals(index, method.invoke(target, periods, null, date))
        assertEquals(0, method.invoke(target, periods, "1", "2028-04-03"))
        assertEquals(2, method.invoke(target, periods, "1.5", "2028-04-03"))
    }
    @Test fun suppliedForeignContextOrLearningFocusOwnerIsRejected() {
        rejected(Transport().apply { response = JSONObject(response).apply { getJSONObject("data").put("participant_id", "foreign") }.toString() })
        rejected(Transport().apply { response = JSONObject(response).apply { getJSONObject("data").getJSONObject("learning_focus").put("participant_id", "foreign") }.toString() })
    }

    @Test fun forbiddenRoleInvalidIdAndHttpErrorsCannotLookEmpty() {
        for (role in listOf("mentor", "operator", "", "PESERTA_ADMIN")) rejected(Transport().apply { profile.put("user_type", role) })
        for (role in listOf("PESERTA", "Peserta")) assertEquals("READY", value(load(Transport().apply { profile.put("user_type", role) }), "State"))
        for (id in listOf("", "../other", "with/slash")) rejected(Transport().apply { profile.put("id", id) })
        for (status in listOf(401, 403, 503)) rejected(Transport().apply { this.status = status })
    }
}

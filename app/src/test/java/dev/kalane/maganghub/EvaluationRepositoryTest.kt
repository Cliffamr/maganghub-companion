package dev.kalane.maganghub

import java.lang.reflect.InvocationTargetException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EvaluationRepositoryTest {
    private class Transport : AttendanceTransport {
        val requests = mutableListOf<AttendanceRequest>()
        var role = "peserta"
        var program: Any = "synthetic-enrollment"
        var monthly = JSONObject().put("data", JSONArray()).put("page", 1).put("page_size", 100).toString()
        var second = """{"data":[],"page":2,"page_size":100,"total":101}"""
        var final = """{"data":[{"grade":"GOOD","recorded_at":"2028-04-03T02:30:00Z","mentor_name":" "},{"grade":"POOR"}]}"""
        var status = 200
        var finalStatus = 200
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            requests += request
            return when (request.path) {
                "/users/me" -> AttendanceResponse(200, JSONObject().put("data", JSONObject().put("id", "synthetic-own").put("user_type", role).put("program_participant_id", program).put("mentor_name", "Mentor Sintetis").put("internship_start_date", "2028-01-31").put("internship_end_date", "2028-04-02")).toString())
                "/monthly-reports" -> AttendanceResponse(status, if (request.query["page"] == "2") second else monthly)
                "/final-assessments" -> AttendanceResponse(finalStatus, final)
                else -> error("Unexpected request ${request.path}")
            }
        }
    }
    private fun repository(t: Transport): Any {
        val type = try { Class.forName("dev.kalane.maganghub.EvaluationRepository") }
        catch (_: ClassNotFoundException) { fail("EvaluationRepository native belum diimplementasikan"); error("unreachable") }
        return type.getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(t)
    }
    private fun value(o: Any, key: String): Any? = o.javaClass.getMethod("get$key").invoke(o)
    private fun load(r: Any, period: String? = null): Any = r.javaClass.getMethod("load", String::class.java).invoke(r, period)
    private fun select(r: Any, s: Any, index: Int): Any = r.javaClass.getMethod("select", s.javaClass, Int::class.javaPrimitiveType).invoke(r, s, index)
    private fun report(s: Any): Any? = value(s, "Report")
    private fun rejected(t: Transport) {
        try { load(repository(t)); fail("Laporan invalid/incomplete tidak boleh menjadi kosong") }
        catch (e: InvocationTargetException) { assertTrue(e.cause is AttendanceRepositoryException) }
    }
    private fun page(vararg rows: JSONObject) = JSONObject().put("data", JSONArray(rows.toList())).put("page", 1).put("page_size", 100).toString()
    private fun row() = JSONObject("""{"start_date":"2028-01-31T00:00:00Z","end_date":"2028-02-28T00:00:00Z","year_month":"2028-02","state":"DRAFT","attendance_discipline_grade":"EXCELLENT","attitude_grade":"GOOD","communication_grade":"SUFFICIENT","initiative_responsibility_grade":"POOR","adaptability_grade":"FUTURE","technical_knowledge_grade":null,"productivity_grade":"GOOD","teamwork_grade":"GOOD","curriculum_assessments":[{"curriculum_item_id":"synthetic-material","subject":null,"grade":null}],"curriculum_achievement_grade":"GOOD","learning_focus":"<b>literal</b>","mentor_feedback":"Komentar sintetis"}""")

    @Test fun ownMonthlyScopeAllGradesDraftAndLiteralContent() {
        val t = Transport().apply { monthly = page(row()) }; val snapshot = load(repository(t)); val report = report(snapshot)!!
        assertEquals(0L, value(snapshot, "SessionVersion")); assertEquals("Draf", value(report, "StatusLabel"))
        assertEquals(listOf("Sangat Baik / SB", "Baik / B", "Cukup / C", "Kurang / K", "-", "Nilai belum tersedia", "Baik / B", "Baik / B"), value(report, "GradeLabels"))
        assertEquals("<b>literal</b>", value(report, "Focus")); assertEquals("Komentar sintetis", value(report, "Feedback"))
        assertEquals("", value(report, "Completion"))
        val assessments = value(report, "Curriculum") as List<*>
        assertEquals(1, assessments.size); assertEquals("Materi kurikulum 1", value(assessments.single()!!, "Subject"))
        val req = t.requests.last(); assertEquals("/monthly-reports", req.path); assertEquals("synthetic-own", req.query["participant_id"])
        assertFalse(req.query.keys.any { it in listOf("period", "start_date", "end_date") })
        assertTrue(t.requests.all { it.method == "GET" && it.body == null })
    }
    @Test fun matchingFirstExactNoFallbackForMismatchedPairAndLocalPeriodSwitch() {
        val t = Transport().apply { monthly = page(row(), row().put("mentor_feedback", "duplicate"), JSONObject().put("year_month", "2028-02").put("state", "COMPLETED")) }
        val r = repository(t); val first = load(r)
        assertEquals("Komentar sintetis", value(report(first)!!, "Feedback"))
        val next = select(r, first, 1)
        assertEquals("Selesai", value(report(next)!!, "StatusLabel"))
        assertEquals(1, t.requests.count { it.path == "/monthly-reports" })
        val mismatch = Transport().apply { monthly = page(row().put("start_date", "2028-01-01").put("year_month", "2028-01")) }
        assertNull(report(load(repository(mismatch))))
    }
    @Test fun missingOneBoundaryFallsBackUnknownStatusAndLegacyOnlyWhenNoItems() {
        val t = Transport().apply { monthly = page(row().apply { remove("end_date"); put("year_month", "2028-01"); put("state", "FUTURE"); put("curriculum_assessments", JSONArray()); put("mentor_feedback", JSONObject.NULL) }) }
        val report = report(load(repository(t)))!!
        assertEquals("Belum Diisi", value(report, "StatusLabel")); assertEquals("Belum ada komentar dari mentor.", value(report, "Feedback"))
        assertEquals("Penilaian kurikulum terdahulu", value((value(report, "Curriculum") as List<*>).single()!!, "Subject"))
    }
    @Test fun readsAll101ReportsBeforeMatchingAndRejectsIncompleteHistory() {
        val t = Transport().apply {
            monthly = JSONObject().put("data", JSONArray((1..100).map { JSONObject().put("id", "synthetic-report-$it").put("year_month", "2027-01") })).put("page", 1).put("page_size", 100).put("total", 101).toString()
            second = JSONObject().put("data", JSONArray().put(row())).put("page", 2).put("page_size", 100).put("total", 101).toString()
        }
        assertNotNull(report(load(repository(t)))); assertEquals(listOf("1", "2"), t.requests.filter { it.path == "/monthly-reports" }.map { it.query["page"] })
        rejected(Transport().apply { monthly = JSONObject(page(row())).put("total", 2).toString() })
    }
    @Test fun malformedMonthlyRoleAndHttpFailuresNeverBecomeEmpty() {
        for (raw in listOf("{}", """{"data":{}}""", page(row().put("learning_focus", JSONObject())), page(row().put("curriculum_assessments", JSONObject())))) rejected(Transport().apply { monthly = raw })
        rejected(Transport().apply { role = "mentor" })
        for (status in listOf(401, 403, 503)) rejected(Transport().apply { this.status = status })
        assertNull(report(load(repository(Transport().apply { monthly = """{"data":null}""" }))))
    }
    @Test fun finalOnlyLastPeriodUsesEnrollmentAndFirstRecordWibMetadata() {
        val t = Transport(); val r = repository(t); val first = load(r)
        assertEquals("HIDDEN", value(first, "FinalState")); assertFalse(t.requests.any { it.path == "/final-assessments" })
        val last = select(r, first, 2); assertEquals("READY", value(last, "FinalState"))
        val final = value(last, "FinalAssessment")!!
        assertEquals("Baik / B", value(final, "GradeLabel")); assertEquals("Mentor Sintetis", value(final, "Mentor"))
        assertTrue((value(final, "RecordedAt") as String).contains("09:30 WIB"))
        assertEquals(mapOf("program_participant_id" to "synthetic-enrollment"), t.requests.last().query)
        select(r, last, 1); select(r, last, 2); assertEquals(1, t.requests.count { it.path == "/final-assessments" })
    }
    @Test fun finalMissingEnrollmentEmptyErrorMalformedAndUnknownRemainDistinct() {
        val noId = Transport().apply { program = JSONObject.NULL }; assertEquals("HIDDEN", value(load(repository(noId), "3"), "FinalState")); assertFalse(noId.requests.any { it.path == "/final-assessments" })
        assertEquals("EMPTY", value(load(repository(Transport().apply { final = """{"data":[]}""" }), "3"), "FinalState"))
        for (t in listOf(Transport().apply { finalStatus = 503 }, Transport().apply { final = """{"data":{}}""" })) assertEquals("ERROR", value(load(repository(t), "3"), "FinalState"))
        val final = value(load(repository(Transport().apply { final = """{"data":[{"grade":"FUTURE","recorded_at":"invalid"}]}""" }), "3"), "FinalAssessment")!!
        assertEquals("-", value(final, "GradeLabel")); assertEquals("invalid", value(final, "RecordedAt"))
    }
    @Test fun finalAuthenticationFailureMustReachExistingSessionLoginBoundary() {
        for (status in listOf(401, 403)) {
            val t = Transport().apply { finalStatus = status }
            try { load(repository(t), "3"); fail("Sesi kedaluwarsa bukan error kartu biasa") }
            catch (e: InvocationTargetException) { assertTrue(e.cause is AttendanceRepositoryException) }
        }
    }
    @Test fun suppliedForeignMonthlyAndFinalOwnersAreNotDisplayed() {
        rejected(Transport().apply { monthly = page(row().put("participant_id", "foreign")) })
        val t = Transport().apply { final = JSONObject().put("data", JSONArray().put(JSONObject().put("program_participant_id", "foreign").put("grade", "GOOD"))).toString() }
        assertEquals("ERROR", value(load(repository(t), "3"), "FinalState"))
        assertNull(value(load(repository(t), "3"), "FinalAssessment"))
    }

    @Test fun reminderBeforeAtAfterCalendarOpeningNeverOpensEditor() {
        val r = repository(Transport())
        val method = r.javaClass.getDeclaredMethod("reminder", AttendancePeriod::class.java, String::class.java).apply { isAccessible = true }
        val period = AttendancePeriod("2028-01-31", "2028-02-28")
        assertTrue((method.invoke(r, period, "2028-02-20") as String).contains("2028-02-21"))
        for (today in listOf("2028-02-21", "2028-02-28", "2028-04-01")) assertEquals("Ingatkan Mentor untuk mengisi evaluasi", method.invoke(r, period, today))
    }
    @Test fun completedInvalidTimestampSurvivesAndAllFinalGradeLabelsMatch() {
        val t = Transport().apply { monthly = page(row().put("state", "COMPLETED").put("completed_at", "invalid")) }
        assertTrue((value(report(load(repository(t)))!!, "Completion") as String).contains("invalid"))
        for ((raw, label) in listOf("EXCELLENT" to "Sangat Baik / SB", "GOOD" to "Baik / B", "SUFFICIENT" to "Cukup / C", "POOR" to "Kurang / K")) {
            val own = Transport().apply { final = JSONObject().put("data", JSONArray().put(JSONObject().put("grade", raw))).toString() }
            assertEquals(label, value(value(load(repository(own), "3"), "FinalAssessment")!!, "GradeLabel"))
        }
    }
    @Test fun finalRetryRepeatsOnlyFinalReadAndInvalidIndexDoesNotFetch() {
        val t = Transport().apply { finalStatus = 503 }; val r = repository(t); val failed = load(r, "3")
        t.finalStatus = 200
        val retry = r.javaClass.getMethod("retryFinal", failed.javaClass).invoke(r, failed)
        assertEquals("READY", value(retry, "FinalState"))
        assertEquals(1, t.requests.count { it.path == "/monthly-reports" }); assertEquals(2, t.requests.count { it.path == "/final-assessments" })
        val before = t.requests.size
        for (index in listOf(-1, 3)) {
            try { select(r, retry, index); fail("Indeks di luar batas harus ditolak") }
            catch (e: InvocationTargetException) { assertTrue(e.cause is AttendanceRepositoryException) }
        }
        assertEquals(before, t.requests.size)
    }
    @Test fun unknownServerClockDoesNotInventReminderDate() {
        val snapshot = load(repository(Transport()))
        assertTrue((value(snapshot, "Reminder") as String).contains("Waktu server belum tersedia"))
    }
}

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

    @Test fun originalMonthAnchorClampsAndDefaultPeriodUsesDeclaredJakartaCalendar() {
        val s = load(Transport(), null)
        val periods = get(s, "Periods") as List<*>
        assertEquals(listOf("2030-01-31/2030-02-27", "2030-02-28/2030-03-30", "2030-03-31/2030-04-02"),
            periods.map { get(it!!, "Start").toString() + "/" + get(it, "End") })
        assertEquals(1, get(s, "SelectedIndex"))
        assertEquals(0, get(load(Transport(), null, "2029-01-01"), "SelectedIndex"))
        assertEquals(2, get(load(Transport(), null, "2031-01-01"), "SelectedIndex"))
        val bad = Transport(); rejects(bad, "2030-02-01")
        assertEquals(listOf("/users/me"), bad.requests.map { it.path })
    }

    @Test fun missingPeriodDoesNotCallPaymentAndBadCalendarNeverBecomesAnInventedPeriod() {
        val t = Transport().apply { profile.remove("internship_start_date") }
        assertTrue((get(load(t, null), "Periods") as List<*>).isEmpty())
        assertEquals(listOf("/users/me"), t.requests.map { it.path })
        rejects(Transport().apply { profile.put("internship_start_date", "2030-02-30") })
        rejects(Transport().apply { profile.put("internship_end_date", "2029-01-01") })
    }

    @Test fun listPaginationCompletesBeforeFirstClaimDetailWithoutReadinessOrParticipantFilters() {
        val t = Transport().apply {
            pages = mutableListOf(JSONObject().put("data", JSONArray().put(JSONObject().put("id", "claim-fixture")))
                .put("total", 2).put("page", 1).put("page_size", 1),
                JSONObject().put("data", JSONArray().put(JSONObject().put("id", "second-claim")))
                .put("total", 2).put("page", 2).put("page_size", 1))
        }
        val s = load(t)
        assertEquals(listOf("/users/me", "/payment/claims", "/payment/claims", "/payment/claims/claim-fixture"), t.requests.map { it.path })
        assertEquals(mapOf("period_start" to "2030-01-31", "page" to "2", "limit" to "1"), t.requests[2].query)
        assertTrue(t.requests.last().query.isEmpty())
        assertTrue(text(s).contains("Pembayaran uang saku telah diajukan"))
        assertFalse(text(s).contains("uang diterima", true))
        rejects(Transport().apply { pages[0].put("total", 2).put("has_more", true) })
    }

    @Test fun ownOwnershipBindingsAndListDerivedClaimIdRejectCrossAccountOrPeriodAndMalformedWire() {
        for (key in listOf("participant_id", "schedule_id", "period_start")) {
            rejects(Transport().apply { pages[0] = JSONObject().put("data", JSONArray().put(JSONObject().put("id", "claim-fixture").put(key, "foreign-fixture"))).put("total", 1) })
            rejects(Transport().apply {
                pages[0] = JSONObject().put("data", JSONArray().put(JSONObject().put("id", "claim-fixture"))).put("total", 1)
                detail.getJSONObject("data").put(key, "foreign-fixture")
            })
        }
        for (id in listOf("../preview", "readiness", "", JSONObject())) rejects(Transport().apply {
            pages[0] = JSONObject().put("data", JSONArray().put(JSONObject().put("id", id))).put("total", 1)
        })
        rejects(Transport().apply { profile.put("user_type", "mentor") })
        for (code in listOf(401,403,429,500)) rejects(Transport().apply { status = code })
        rejects(Transport().apply { readiness = JSONObject().put("data", JSONArray()) })
        rejects(Transport().apply { readiness.getJSONObject("data").put("ready", "true") })
    }

    @Test fun missingScheduleSkipsReadinessAndNeverFallsBackToIntentOrInventedIdentity() {
        val t = Transport().apply { profile.remove("internship_batch_id"); profile.remove("schedule_id") }
        assertTrue(text(load(t)).contains("belum dapat dipastikan", true))
        assertEquals(listOf("/users/me", "/payment/claims"), t.requests.map { it.path })
        val fallback = Transport().apply { profile.remove("internship_batch_id") }
        load(fallback)
        assertEquals("ignored-schedule", fallback.requests.last().query["schedule_id"])
    }

    @Test fun detailShowsDayBreakdownDatesMaskedSnapshotNeverAmountOrTransfer() {
        val t = Transport().apply {
            pages[0] = JSONObject().put("data", JSONArray().put(JSONObject().put("id", "claim-fixture"))).put("total", 1)
            detail = JSONObject("""{"data":{"id":"claim-fixture","submitted_at":"2030-02-27T09:00:00+07:00","total_working_days":2,"payable_days":1,"present_days":1,"missing_days":1,"amount":999999,"status":"PAID","paid_at":"2030-03-01","bank_account_snapshot":{"bank_name":"BANK-FIXTURE","account_number":"000012345678","account_holder_name":"PENERIMA SINTETIS"},"bank_account":{"account_number":"FALLBACK-SECRET"},"calculation_snapshot":{"attendance":{"missing_dates":["2030-02-27"]},"working_day_calendar":{"applied_holidays":[{"date":"2030-02-01","name":"Libur fixture"}]}}}}""")
        }
        val rendered = text(load(t))
        for (expected in listOf("Hari dibayar", "Hari tidak dibayar", "2030-02-27", "Libur fixture", "BANK-FIXTURE", "5678", "WIB")) assertTrue(expected, rendered.contains(expected))
        for (secret in listOf("999999", "000012345678", "FALLBACK-SECRET", "PAID", "uang diterima")) assertFalse(secret, rendered.contains(secret))
        t.detail.getJSONObject("data").put("payable_days", -1); rejects(t)
    }

    @Test fun readinessCoversMentorParticipantManagerUnknownAndUnpaidWarningWithoutPermissionToSubmit() {
        val t = Transport().apply { readiness = JSONObject("""{"data":{"ready":false,"blockers":[{"code":"ATTENDANCE_PENDING_APPROVAL"},{"code":"MONTHLY_REPORT_INCOMPLETE"},{"code":"BANK_ACCOUNT_INCOMPLETE"},{"code":"INTERNSHIP_AGREEMENT_INCOMPLETE"},{"code":"FINAL_SURVEY_NOT_CONFIGURED"},{"code":"MENTOR_FINAL_SURVEY_NOT_CONFIGURED"},{"code":"FIXTURE_UNKNOWN","message":"Fixture perlu ditinjau"}],"requirements":{"bank_account":true,"internship_agreement":true},"final_survey":{"required":true,"participant_configured":true,"participant_answered":false,"mentor_required":true,"mentor_configured":true,"mentor_answered":false},"period_end_attendance":{"requires_unpaid_acknowledgement":true,"date":"2030-02-27"},"submission_window":{"is_open":false}}}""") }
        val rendered = text(load(t))
        for (expected in listOf("Mentor", "Survei peserta", "Survei Mentor", "Rekening", "Perjanjian", "Pengelola", "Fixture perlu ditinjau", "2030-02-27", "tidak dibayar", "belum dapat dipastikan")) assertTrue(expected, rendered.contains(expected))
    }

    @Test fun ineligibleShortCircuitsWindowAndOtherBlockersAndPreservesJustification() {
        for (code in listOf("PARTICIPANT_PAYMENT_INELIGIBLE", "PARTICIPANT_NOT_ELIGIBLE")) {
            val t = Transport().apply { readiness = JSONObject().put("data", JSONObject().put("ready", false)
                .put("blockers", JSONArray().put(JSONObject().put("code", code).put("justification", "KEPUTUSAN-SINTETIS"))
                    .put(JSONObject().put("code", "ATTENDANCE_PENDING_APPROVAL")))
                .put("submission_window", JSONObject().put("is_open", true))) }
            val s = load(t)
            assertEquals(1, (get(s, "Rows") as List<*>).size)
            assertFalse(text(s).contains("Jendela"))
            if (code == "PARTICIPANT_PAYMENT_INELIGIBLE") assertTrue(text(s).contains("KEPUTUSAN-SINTETIS"))
        }
    }

    @Test fun readyFlagCannotOverrideUnknownChecklistOrContradictoryBlockers() {
        val t = Transport().apply { readiness = JSONObject("""{"data":{"ready":true,"blockers":[{"code":"FIXTURE_UNKNOWN","message":"Perlu ditinjau"}]}}""") }
        assertTrue(get(load(t), "Message").toString().contains("belum dapat dipastikan"))
        t.readiness = JSONObject("""{"data":{"ready":true}}""")
        assertTrue(get(load(t), "Message").toString().contains("belum dapat dipastikan"))
        t.readiness = JSONObject("""{"data":{"ready":true,"blockers":[],"final_survey":{"required":true,"participant_configured":true}}}""")
        assertTrue(get(load(t), "Message").toString().contains("belum dapat dipastikan"))
    }

    @Test fun windowUsesKnownZonesAndInvalidTimesAreUncertainNotClosedOrPaid() {
        for (zone in listOf("WIB", "Asia/Jakarta", "WITA", "Asia/Makassar", "WIT", "Asia/Jayapura")) {
            val t = Transport().apply { readiness = JSONObject("""{"data":{"ready":true,"blockers":[],"submission_window":{"is_open":true,"opens_at":"2030-01-01T00:00:00Z","closes_at":"2030-05-01T00:00:00Z","time_zone":"$zone"}}}""") }
            assertTrue(text(load(t)).contains("terbuka"))
            t.readiness.getJSONObject("data").getJSONObject("submission_window").put("time_zone", "Mars/Unknown")
            assertTrue(text(load(t)).contains("belum dapat dipastikan"))
        }
    }

    companion object {
        private fun profile() = JSONObject().put("id", "participant-fixture").put("user_type", "peserta")
            .put("internship_batch_id", "schedule-fixture").put("schedule_id", "ignored-schedule")
            .put("internship_start_date", "2030-01-31").put("internship_end_date", "2030-04-02")
    }
}

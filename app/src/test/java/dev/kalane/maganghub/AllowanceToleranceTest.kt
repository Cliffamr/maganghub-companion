package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Synthetic transport only; shapes follow docs/PARITY-ALLOWANCE.md, no real backend recording exists. */
class AllowanceToleranceTest {
    private class Fake(
        val claims: JSONObject = JSONObject().put("data", JSONArray()).put("total", 0),
        val detail: JSONObject = JSONObject().put("data", JSONObject().put("id", "claim-1")),
        val readiness: JSONObject = JSONObject().put("data", JSONObject().put("ready", false).put("blockers", JSONArray()))
    ) : AttendanceTransport {
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            val body = when (request.path) {
                "/users/me" -> JSONObject().put("data", JSONObject().put("id", "p-1").put("user_type", "peserta")
                    .put("internship_batch_id", "s-1").put("internship_start_date", "2030-01-31").put("internship_end_date", "2030-04-02"))
                "/payment/claims" -> claims
                "/payment/claims/claim-1" -> detail
                "/payment/claims/readiness" -> readiness
                else -> throw AssertionError(request.path)
            }
            return AttendanceResponse(200, body.toString())
        }
    }

    private fun claimList(row: JSONObject) = JSONObject().put("data", JSONArray().put(row)).put("total", 1)
    private fun load(t: Fake) = AllowanceRepository(t).load("2030-01-31", "2030-03-01")
    private fun text(s: AllowanceSnapshot) = s.message + s.rows.joinToString { it.title + " " + it.detail }
    private fun failure(t: Fake): String = try { load(t); fail("must fail closed"); "" } catch (e: AttendanceRepositoryException) { e.message.orEmpty() }

    @Test fun periodStartAsTimestampOfTheSameDayIsAccepted() {
        for (stamp in listOf("2030-01-31T00:00:00Z", "2030-01-31T00:00:00+07:00", "2030-01-31T00:00:00.000Z")) {
            val t = Fake(claims = claimList(JSONObject().put("id", "claim-1").put("period_start", stamp)))
            assertTrue(stamp, text(load(t)).contains("telah diajukan"))
        }
    }

    @Test fun periodStartOnAnotherDayIsStillForeignAndReportsItsCode() {
        val t = Fake(claims = claimList(JSONObject().put("id", "claim-1").put("period_start", "2030-02-28T00:00:00Z")))
        val message = failure(t)
        assertTrue(message, message.contains("(kode: milik.period_start)"))
        assertFalse(message.contains("2030"))
    }

    @Test fun digitStringCountsAreAcceptedButSignedOrFreeTextAreNot() {
        val ok = Fake(claims = claimList(JSONObject().put("id", "claim-1")),
            detail = JSONObject().put("data", JSONObject().put("id", "claim-1").put("total_working_days", "20").put("payable_days", "18")))
        assertTrue(text(load(ok)).contains("Hari dibayar 18"))
        for (bad in listOf("-1", "1.5", "dua", "", " 3")) {
            val t = Fake(claims = claimList(JSONObject().put("id", "claim-1")),
                detail = JSONObject().put("data", JSONObject().put("id", "claim-1").put("payable_days", bad)))
            assertTrue(bad, failure(t).contains("(kode: bidang.payable_days)"))
        }
    }

    @Test fun malformedInformationRowsDegradeToUncertainInsteadOfFailingTheScreen() {
        val detail = JSONObject("""{"data":{"id":"claim-1","total_working_days":2,"payable_days":1,
            "bank_account_snapshot":"not-an-object","calculation_snapshot":{"attendance":{"present_dates":[{"x":1}]}}}}""")
        val s = load(Fake(claims = claimList(JSONObject().put("id", "claim-1")), detail = detail))
        val rendered = text(s)
        assertTrue(rendered, rendered.contains("Rekening snapshot Belum dapat dipastikan"))
        assertTrue(rendered.contains("Hari dibayar 1"))
    }

    @Test fun malformedSubmissionWindowDoesNotHideReadiness() {
        val readiness = JSONObject("""{"data":{"ready":false,"blockers":[],"submission_window":{"is_open":"yes"}}}""")
        val rendered = text(load(Fake(readiness = readiness)))
        assertTrue(rendered, rendered.contains("Waktu pengajuan belum dapat dipastikan"))
        assertTrue(rendered.contains("Belum siap menurut data resmi"))
    }

    @Test fun identityAndBooleanFieldsStayFailClosedWithCodes() {
        assertTrue(failure(Fake(readiness = JSONObject("""{"data":{"ready":"true","blockers":[]}}"""))).contains("(kode: bidang.ready)"))
        assertTrue(failure(Fake(claims = claimList(JSONObject().put("id", "../x")))).contains("(kode: klaim.id)"))
    }

    @Test fun failureCodePolicyKeepsOnlyFixedShapeLabels() {
        assertEquals("milik.period_start", AllowanceFailurePolicy.codeOf("Data resmi Uang Saku belum dapat diverifikasi lengkap (kode: milik.period_start). Coba muat ulang."))
        assertEquals("http.403", AllowanceFailurePolicy.codeOf("Akses data ditolak (HTTP 403). Periksa akses akun."))
        assertEquals("lainnya", AllowanceFailurePolicy.codeOf("(kode: Rp 1.000.000 / 1234567890)"))
        assertEquals("lainnya", AllowanceFailurePolicy.codeOf(null))
        assertEquals("2030-01-31", AllowanceFailurePolicy.sameDay("2030-01-31T10:00:00Z"))
        assertEquals("2030-1-31T", AllowanceFailurePolicy.sameDay("2030-1-31T"))
        assertEquals("kode bidang.ready, 5 menit lalu", AllowanceFailurePolicy.describe("bidang.ready", 1_000_000L, 1_300_000L))
        assertNull(AllowanceFailurePolicy.describe("eyJ.secret token", 1L, 2L))
        assertNull(AllowanceFailurePolicy.describe(null, 1L, 2L))
    }

    /** Shape captured from a real account HAR (values replaced with synthetic ones): empty list reports page 0. */
    @Test fun realEmptyListWithPageZeroFallsThroughToReadiness() {
        val requests = mutableListOf<AttendanceRequest>()
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                requests += request
                val body = when (request.path) {
                    "/users/me" -> """{"data":{"id":"aaaa1111-2222-4333-8444-555555555555","user_type":"Peserta",
                        "internship_batch_id":"bbbb1111-2222-4333-8444-555555555555",
                        "internship_start_date":"2026-11-16T00:00:00+07:00","internship_end_date":"2027-05-15T00:00:00+07:00"}}"""
                    "/payment/claims" -> """{"data":[],"page":0,"page_size":0,"total":0}"""
                    "/payment/claims/readiness" -> """{"data":{"ready":false,"participant_id":"aaaa1111-2222-4333-8444-555555555555",
                        "schedule_id":"bbbb1111-2222-4333-8444-555555555555","period_start":"2026-11-16","period_end":"2026-12-15",
                        "submission_window":{"opens_at":"2026-12-16T00:00:00+07:00","closes_at":"2026-12-20T23:59:59.999999999+07:00",
                        "is_open":false,"time_zone":"WIB","source":"default"},
                        "requirements":{"bank_account":true,"internship_agreement":true},
                        "blockers":[{"code":"SUBMISSION_WINDOW_CLOSED","message":"Jendela pengajuan sudah ditutup"}],
                        "period_end_attendance":{"date":"2026-12-15","requires_unpaid_acknowledgement":false},
                        "final_survey":{"required":false,"participant_configured":false,"participant_answered":false,
                        "mentor_required":false,"mentor_configured":false,"mentor_answered":false}}}"""
                    else -> throw AssertionError(request.path)
                }
                return AttendanceResponse(200, body)
            }
        }
        val s = AllowanceRepository(transport).load(null, "2026-12-14")
        assertEquals(listOf("/users/me", "/payment/claims", "/payment/claims/readiness"), requests.map { it.path })
        assertEquals(mapOf("participant_id" to "aaaa1111-2222-4333-8444-555555555555",
            "schedule_id" to "bbbb1111-2222-4333-8444-555555555555", "period_start" to "2026-11-16"), requests[2].query)
        val rendered = text(s)
        assertTrue(rendered, s.message.startsWith("Belum siap menurut data resmi"))
        assertTrue(rendered, rendered.contains("Rekening Lengkap menurut data resmi."))
        assertTrue(rendered, rendered.contains("Jendela belum dibuka") || rendered.contains("Jendela sudah ditutup"))
    }
}

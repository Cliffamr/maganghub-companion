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
}

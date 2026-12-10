package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ResignationPolicyTest {
    @Test fun attendanceMovesMinimumEffectiveDateToFollowingServerDay() {
        val type = try { Class.forName("dev.kalane.maganghub.ResignationPolicy") }
        catch (_: ClassNotFoundException) { fail("ResignationPolicy belum diimplementasikan"); return }
        val policy = type.getField("INSTANCE").get(null)
        val minimum = type.getMethod("minimumDate", JSONObject::class.java, String::class.java)
        assertEquals("2027-01-01", minimum.invoke(policy,
            JSONObject("""{"date":"2026-12-31","has_attendance":true}"""), "2026-12-31"))
        assertEquals("2026-12-31", minimum.invoke(policy,
            JSONObject("""{"date":"2026-12-31","has_attendance":false}"""), "2026-12-31"))
    }
    private fun call(name: String, vararg args: Any): Any? {
        val type = Class.forName("dev.kalane.maganghub.ResignationPolicy")
        val method = type.methods.firstOrNull { it.name == name }
        assertNotNull("Kebijakan $name belum diimplementasikan", method)
        return method!!.invoke(type.getField("INSTANCE").get(null), *args)
    }
    private fun context() = JSONObject("""{"profile":{"id":"fixture","user_type":"peserta","internship_start_date":"2026-01-01","internship_end_date":"2027-01-01","participant_status":{"active_internship":true}},"home":{"date":"2026-12-10","has_attendance":false},"today":"2026-12-10","current":null}""")
    private fun input() = JSONObject().put("category", "HEALTH_ISSUE").put("reason", "Alasan pengunduran diri untuk pengujian.")
        .put("effective_date", "2026-12-10").put("mime", "application/pdf").put("size", 100)
    private fun errors(c: JSONObject = context(), i: JSONObject = input(), confirmed: Boolean = true) =
        call("errors", c, i, confirmed) as List<*>

    @Test fun formRejectsMissingConfirmationInvalidCategoryReasonDateMimeAndSize() {
        assertTrue(errors().isEmpty())
        assertFalse(errors(confirmed = false).isEmpty())
        for ((key, value) in listOf("category" to "UNKNOWN", "reason" to "x".repeat(19), "reason" to "x".repeat(1001),
            "effective_date" to "2026-02-30", "effective_date" to "2026-12-09", "mime" to "text/html", "size" to 0, "size" to 52428801)) {
            assertFalse("Harus menolak $key=$value", errors(i = input().put(key, value)).isEmpty())
        }
        for (mime in listOf("application/pdf", "image/jpeg", "image/png")) {
            assertTrue(errors(i = input().put("mime", mime).put("size", 52428800)).isEmpty())
        }
    }
    @Test fun currentLocksDraftSubmittedEffectiveButAllowsRejectedAndCancelled() {
        for (status in listOf("DRAFT", "SUBMITTED", "EFFECTIVE", "UNKNOWN")) {
            assertFalse(errors(c = context().put("current", JSONObject().put("status", status))).isEmpty())
        }
        for (status in listOf("REJECTED", "CANCELLED")) {
            assertTrue(errors(c = context().put("current", JSONObject().put("status", status))).isEmpty())
            assertEquals(status, call("displayStatus", JSONObject().put("status", status).put("effective_date", "2026-01-01"), "2026-12-10"))
        }
        assertEquals("EFFECTIVE", call("displayStatus", JSONObject().put("status", "SUBMITTED").put("effective_date", "2026-12-10"), "2026-12-10"))
        assertFalse(errors(c = context().apply { getJSONObject("profile").getJSONObject("participant_status").put("active_internship", false) }).isEmpty())
        assertFalse(errors(c = context().apply { getJSONObject("home").put("has_attendance", "false") }).isEmpty())
    }
    @Test fun cancellationIsReadOnlyDeadlineAwareAndExpiredNotesHidden() {
        val row = JSONObject().put("effective_date", "2026-12-12")
        assertTrue(call("cancellationSummary", row, "2026-12-10").toString().contains("Belum ada permohonan pembatalan dari mentor."))
        row.put("cancellation", JSONObject().put("status", "PENDING").put("reason", "Alasan mentor").put("requested_at", "2026-12-09"))
        assertTrue(call("cancellationSummary", row, "2026-12-10").toString().contains("3 hari"))
        row.getJSONObject("cancellation").put("status", "EXPIRED").put("decision_notes", "CATATAN_RAHASIA")
        assertFalse(call("cancellationSummary", row, "2026-12-12").toString().contains("CATATAN_RAHASIA"))
    }
    @Test fun malformedCurrentAndInvalidOptionalProfileStatusCannotEnableNewForm() {
        assertFalse(errors(c = context().put("current", "not-a-record")).isEmpty())
        assertFalse(errors(c = context().put("current", JSONObject.NULL).apply {
            getJSONObject("profile").getJSONObject("participant_status").put("active_internship", "true")
        }).isEmpty())
    }
    @Test fun letterUrlAllowsSignedHttpsButRejectsLocalHostsCredentialsAndNonHttps() {
        assertEquals("https://storage.example.org/letter.pdf?signature=abc", call("safeLetterUrl", "https://storage.example.org/letter.pdf?signature=abc"))
        for (url in listOf("http://example.org/a", "https://user:secret@example.org/a", "https://localhost/a", "https://127.0.0.1/a", "https://10.0.0.1/a", "https://example.org/a?access_token=secret", "javascript:alert(1)", "https://example.org:444/a", "https://example.org/a#secret")) {
            assertNull(url, call("safeLetterUrl", url))
        }
    }
}

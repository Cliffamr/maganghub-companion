package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ScheduledSubmitRepositoryTest {
    private class Transport : AttendanceTransport {
        var mutations = 0
        var attendance: JSONObject? = null
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            if (request.method != "GET") { mutations++; return AttendanceResponse(503, "{}", false) }
            val data: Any = when (request.path) {
                "/users/me" -> profile()
                "/system/time" -> JSONObject().put("datetime", "2026-12-10T16:00:00Z").put("timezone", "Asia/Jakarta")
                "/users/me/home" -> JSONObject().put("date", "2026-12-10").put("has_attendance", attendance != null).put("is_holiday", false).put("is_scheduled_off_day", false)
                "/attendances" -> org.json.JSONArray().apply { attendance?.let { put(it) } }
                else -> org.json.JSONArray()
            }
            return AttendanceResponse(200, JSONObject().put("data", data).toString(), false)
        }
    }

    private fun send(transport: Transport, allow: () -> Boolean): SubmitResult {
        val method = AttendanceRepository::class.java.methods.firstOrNull { it.name == "submitScheduled" }
        assertNotNull("Scheduled-only pre-dispatch guard is not implemented", method)
        return method!!.invoke(AttendanceRepository(transport), snapshot(), input(), allow) as SubmitResult
    }

    @Test fun revokedScheduledConsentNeverMutates() {
        val transport = Transport()
        assertFalse(send(transport) { false }.confirmed)
        assertEquals(0, transport.mutations)
    }

    @Test fun existingAbsentRecordMustNotBeOverwrittenBySchedule() {
        val transport = Transport().apply { attendance = JSONObject().put("date", "2026-12-10").put("participant_id", "own").put("status", "ABSENT") }
        assertFalse(send(transport) { true }.confirmed)
        assertEquals(0, transport.mutations)
    }

    @Test fun scheduledTransportFailureNeverRetries() {
        val transport = Transport()
        val result = send(transport) { true }
        assertFalse(result.confirmed)
        assertTrue(result.uncertain)
        assertEquals(1, transport.mutations)
    }

    companion object {
        private fun profile() = JSONObject().put("id", "own").put("user_type", "peserta")
            .put("internship_start_date", "2026-12-01").put("internship_end_date", "2026-12-31")
            .put("participant_status", JSONObject().put("active_internship", true))
        private fun snapshot() = AttendanceSnapshot("2026-12-10", profile(), null, null, null, false, true, "", 0L)
        private fun input() = AttendanceInput("PRESENT", "a".repeat(100), "b".repeat(100), "c".repeat(100), "", true, -6.2, 106.8, 1000L)
    }
}

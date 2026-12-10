package dev.kalane.maganghub

import java.lang.reflect.InvocationTargetException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Read-only fixtures. Missing monitor classes must fail an assertion, not compilation. */
class ReviewMonitorRepositoryTest {
    private class Transport : AttendanceTransport {
        val requests = mutableListOf<AttendanceRequest>()
        val bodies = mutableMapOf(
            "/users/me" to JSONObject().put("data", JSONObject()
                .put("id", "participant-own").put("user_type", "peserta")
                .put("internship_start_date", "2026-12-01")
                .put("internship_end_date", "2026-12-31")).toString(),
            "/attendances" to page(), "/daily-logs" to page(),
            "/users/announcements" to page()
        )
        var unavailablePath: String? = null
        var extraPage: Pair<String, String>? = null
        override fun execute(request: AttendanceRequest): AttendanceResponse {
            requests += request
            if (request.path == extraPage?.first && request.query["page"] == "2") return AttendanceResponse(200, extraPage!!.second)
            if (request.path == unavailablePath || request.query["page"]?.let { it != "1" } == true) {
                return AttendanceResponse(503, "{}")
            }
            return bodies[request.path]?.let { AttendanceResponse(200, it) }
                ?: AttendanceResponse(404, "{}")
        }
    }

    private fun repository(transport: Transport): Any {
        val type = try { Class.forName("dev.kalane.maganghub.ReviewMonitorRepository") }
        catch (_: ClassNotFoundException) {
            fail("ReviewMonitorRepository belum diimplementasikan")
            error("unreachable")
        }
        return type.getDeclaredConstructor(AttendanceTransport::class.java)
            .apply { isAccessible = true }.newInstance(transport)
    }

    private fun snapshot(repository: Any): Any = repository.javaClass.getMethod("snapshot").invoke(repository)
    private fun value(model: Any, property: String): Any? = model.javaClass.getMethod("get$property").invoke(model)
    @Suppress("UNCHECKED_CAST")
    private fun states(snapshot: Any) = value(snapshot, "States") as Map<String, String>
    @Suppress("UNCHECKED_CAST")
    private fun notices(snapshot: Any) = value(snapshot, "Notices") as Map<String, Any>

    private fun assertRejected(transport: Transport) {
        // Resolve the missing class outside the catch: absent production code is RED, not rejection success.
        val repository = repository(transport)
        try {
            snapshot(repository)
            fail("Data tidak terbukti lengkap/milik akun harus ditolak, bukan snapshot kosong")
        } catch (error: InvocationTargetException) {
            assertTrue("Penolakan harus exception domain, bukan assertion fixture", error.cause is Exception)
        }
        assertTrue("Polling tidak boleh mengubah data", transport.requests.all { it.method == "GET" && it.body == null })
    }

    @Test fun readsOnlyOwnIdentityAndEntireInternshipRangeWithoutAttendanceMutation() {
        val transport = Transport()
        val profile = JSONObject(transport.bodies.getValue("/users/me")).getJSONObject("data")
            .put("internship_start_date", "2026-11-16T00:00:00.000Z")
            .put("internship_end_date", "2027-01-15T00:00:00+00:00")
        transport.bodies["/users/me"] = JSONObject().put("data", profile).toString()
        val result = snapshot(repository(transport))
        assertEquals("participant-own", value(result, "AccountId"))
        assertEquals(0L, value(result, "SessionVersion"))
        assertTrue(states(result).isEmpty())
        assertTrue(notices(result).isEmpty())
        assertEquals("/users/me", transport.requests.first().path)
        val allowed = setOf("/users/me", "/attendances", "/daily-logs", "/users/announcements")
        assertTrue(transport.requests.all { it.path in allowed && it.method == "GET" && it.body == null })
        val reviews = transport.requests.filter { it.path == "/attendances" || it.path == "/daily-logs" }
        assertTrue(reviews.all { it.query["participant_id"] == "participant-own" && it.query["limit"] == "100" })
        val attendance = reviews.single { it.path == "/attendances" }
        assertEquals("2026-11-16", attendance.query["start_date"])
        assertEquals("2027-01-15", attendance.query["end_date"])
        val months = reviews.filter { it.path == "/daily-logs" }.map { it.query["date"] }
        assertEquals(listOf("2026-11-01", "2026-12-01", "2027-01-01"), months.sortedBy { it })
        val announcements = transport.requests.single { it.path == "/users/announcements" }
        assertEquals("1", announcements.query["page"])
        assertEquals("100", announcements.query["limit"])
    }

    @Test fun rejectsForeignMissingAndMistypedOwnershipInEitherReviewSource() {
        for (path in listOf("/attendances", "/daily-logs")) {
            for (owner in listOf("participant-other", JSONObject.NULL, 123)) {
                val transport = Transport()
                val row = if (path == "/attendances") attendance() else log()
                row.put("participant_id", owner)
                transport.bodies[path] = page(listOf(row))
                assertRejected(transport)
            }
            val transport = Transport()
            val row = if (path == "/attendances") attendance() else log()
            row.remove("participant_id")
            transport.bodies[path] = page(listOf(row))
            assertRejected(transport)
        }
    }

    @Test fun everyPartialListFailsClosedWhenRemainingPagesCannotBeRead() {
        for (path in listOf("/attendances", "/daily-logs", "/users/announcements")) {
            val transport = Transport()
            val row = when (path) {
                "/attendances" -> attendance()
                "/daily-logs" -> log()
                else -> announcement("official-1")
            }
            transport.bodies[path] = page(listOf(row), total = 2)
            assertRejected(transport)
        }
    }

    @Test fun hundredOf101AnnouncementsCannotSilentlyBecomeACompleteSnapshot() {
        val transport = Transport()
        transport.bodies["/users/announcements"] = page((1..100).map { announcement("official-$it") }, total = 101)
        assertRejected(transport)
    }

    @Test fun completeSecondPageIsReadBeforeReturningAllAnnouncements() {
        val transport = Transport()
        transport.bodies["/users/announcements"] = page((1..100).map { announcement("official-$it") }, total = 101)
        transport.extraPage = "/users/announcements" to JSONObject(page(listOf(announcement("official-101")), total = 101))
            .put("page", 2).toString()
        val result = snapshot(repository(transport))
        assertEquals(101, states(result).size)
        assertEquals(101, notices(result).size)
        assertEquals(listOf("1", "2"), transport.requests.filter { it.path == "/users/announcements" }.map { it.query["page"] })
        assertTrue(transport.requests.all { it.method == "GET" })
    }

    @Test fun failedRequiredReadCannotBeConvertedIntoAnEmptySuccessfulBaseline() {
        for (path in listOf("/users/me", "/attendances", "/daily-logs", "/users/announcements")) {
            assertRejected(Transport().apply { unavailablePath = path })
        }
    }

    @Test fun rejectsUnparseableOrOutOfInternshipReviewDates() {
        for (path in listOf("/attendances", "/daily-logs")) {
            for (date in listOf("2026-11-30", "2027-01-01", "2026-02-30", "not-a-date")) {
                val transport = Transport()
                val row = if (path == "/attendances") attendance(date) else log(date)
                transport.bodies[path] = page(listOf(row))
                assertRejected(transport)
            }
        }
    }

    @Test fun profileNeedsAValidOrderedInternshipRange() {
        for ((start, end) in listOf("2026-02-30" to "2026-12-31", "2026-12-31" to "2026-12-01", "" to "2026-12-31")) {
            val transport = Transport()
            val profile = JSONObject(transport.bodies.getValue("/users/me")).getJSONObject("data")
                .put("internship_start_date", start).put("internship_end_date", end)
            transport.bodies["/users/me"] = JSONObject().put("data", profile).toString()
            assertRejected(transport)
        }
    }

    @Test fun actualApprovalRemainsEligibleWhenCompletedLogWouldDisplayPendingWithoutLeakingReportText() {
        val transport = Transport()
        transport.bodies["/attendances"] = page(listOf(
            attendance("2026-12-01", "APPROVED"), attendance("2026-12-02", "SUBMITTED"),
            attendance("2026-12-03", "REJECTED"), attendance("2026-12-04", "APPROVED").put("status", "ON_LEAVE"),
            attendance("2026-12-05", "FUTURE_STATE"), attendance("2026-12-06").apply { remove("approval_status") },
            attendance("2026-12-07", "APPROVED")
        ))
        transport.bodies["/daily-logs"] = page(listOf(
            log("2026-12-01", "SUBMITTED"), log("2026-12-02", "NEEDS_REVISION"),
            log("2026-12-03", "COMPLETED"), log("2026-12-04", "SUBMITTED"),
            log("2026-12-05", "APPROVED"), log("2026-12-06", "SUBMITTED"),
            log("2026-12-07", "COMPLETED")
        ))
        val result = snapshot(repository(transport))
        val current = states(result)
        val byDate = notices(result).values.associateBy { value(it, "Date") as? String }
        for ((date, expected) in mapOf("2026-12-01" to "approved", "2026-12-02" to "revision", "2026-12-03" to "rejected", "2026-12-04" to "approvedLeave", "2026-12-07" to "approved")) {
            val notice = byDate[date]
            assertNotNull("Status terverifikasi perlu notice bertanggal", notice)
            assertEquals(expected, current[value(notice!!, "Id") as String])
        }
        val eligible = setOf("approved", "approvedLeave", "revision", "rejected")
        assertEquals("APPROVED + COMPLETED tetap eligible; status log APPROVED bukan approval kehadiran", 5, current.values.count { it in eligible })
        for ((id, notice) in notices(result)) {
            assertEquals(id, value(notice, "Id"))
            val text = "${value(notice, "Title")} ${value(notice, "Body")}"
            assertFalse("Isi laporan pribadi tidak boleh masuk notifikasi", text.contains("PRIVATE_REPORT_FIXTURE"))
            assertFalse(text.contains("participant-own"))
        }
    }

    @Test fun enabledAnnouncementsAcceptUnknownTypesWithoutInventingAnEventTimestampAndSanitizeHtml() {
        val transport = Transport()
        val enabled = announcement("official-1").put("type", "FUTURE_OFFICIAL_TYPE")
            .put("title", "<b>Jadwal resmi</b>")
            .put("content", "<p>Buka <b>portal</b> &amp; periksa jadwal.</p><script>tracking()</script><style>.hidden{color:red}</style>")
        transport.bodies["/users/announcements"] = page(listOf(enabled, announcement("disabled").put("enabled", false)))
        val result = snapshot(repository(transport))
        assertEquals(setOf("announcement:official-1"), states(result).keys)
        val notice = notices(result).getValue("announcement:official-1")
        assertEquals("announcement:official-1", value(notice, "Id"))
        assertNull("created_at bukan tanggal laporan atau event wajib", value(notice, "Date"))
        val body = value(notice, "Body") as String
        assertTrue(body.replace(Regex("\\s+"), " ").contains("Buka portal & periksa jadwal."))
        val text = "${value(notice, "Title")} $body"
        assertFalse(text.contains("<"))
        assertFalse(text.contains("tracking()"))
        assertFalse(text.contains("color:red"))
        val fingerprint = states(result).getValue("announcement:official-1")
        assertTrue(fingerprint.startsWith("announcement:"))
        assertFalse(fingerprint.contains("Jadwal"))
        assertFalse(fingerprint.contains("portal"))
        assertEquals(fingerprint, states(snapshot(repository(transport))).getValue("announcement:official-1"))
        enabled.put("content", "Perubahan jadwal resmi")
        transport.bodies["/users/announcements"] = page(listOf(enabled))
        assertNotEquals(fingerprint, states(snapshot(repository(transport))).getValue("announcement:official-1"))
    }

    @Test fun officialIsoRecordDatesKeepTheirCalendarDateWithoutDeviceZoneConversion() {
        val transport = Transport()
        transport.bodies["/attendances"] = page(listOf(attendance("2026-12-10T00:00:00.000Z", "APPROVED")))
        transport.bodies["/daily-logs"] = page(listOf(log("2026-12-10T00:00:00+07:00", "COMPLETED")))
        val result = snapshot(repository(transport))
        val notice = notices(result).getValue("report:2026-12-10")
        assertEquals("2026-12-10", value(notice, "Date"))
        assertEquals("approved", states(result).getValue("report:2026-12-10"))
    }

    @Test fun numericAnnouncementIdsDoNotDisableTheEntireReviewMonitor() {
        val transport = Transport()
        transport.bodies["/users/announcements"] = page(listOf(announcement("temporary").put("id", 17)))
        val result = snapshot(repository(transport))
        assertTrue("announcement:17" in states(result))
        assertTrue("announcement:17" in notices(result))
    }

    @Test fun announcementsRequireValidIdentifiersStringContentAndBooleanEnabled() {
        for (field in listOf("id", "title", "content", "type", "enabled")) {
            for (bad in listOf(JSONObject.NULL, if (field == "id") 1.5 else 1, if (field == "enabled") "true" else false)) {
                val transport = Transport()
                transport.bodies["/users/announcements"] = page(listOf(announcement("official-1").put(field, bad)))
                assertRejected(transport)
            }
            val transport = Transport()
            transport.bodies["/users/announcements"] = page(listOf(announcement("official-1").apply { remove(field) }))
            assertRejected(transport)
        }
    }

    companion object {
        private fun page(rows: List<JSONObject> = emptyList(), total: Int = rows.size) = JSONObject()
            .put("data", JSONArray(rows)).put("page", 1).put("limit", 100).put("page_size", 100).put("total", total).toString()
        private fun attendance(date: String = "2026-12-10", approval: String = "APPROVED") = JSONObject()
            .put("id", "attendance-$date").put("participant_id", "participant-own").put("date", date)
            .put("status", "PRESENT").put("approval_status", approval)
            .put("leave_reason", "PRIVATE_REPORT_FIXTURE")
        private fun log(date: String = "2026-12-10", state: String = "SUBMITTED") = JSONObject()
            .put("id", "log-$date").put("participant_id", "participant-own").put("date", date).put("state", state)
            .put("activity_log", "PRIVATE_REPORT_FIXTURE").put("lesson_learned", "PRIVATE_REPORT_FIXTURE")
            .put("obstacles", "PRIVATE_REPORT_FIXTURE")
        private fun announcement(id: String) = JSONObject().put("id", id).put("title", "Pengumuman resmi")
            .put("content", "Periksa informasi resmi di portal.").put("type", "INFO").put("enabled", true)
    }
}

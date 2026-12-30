package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ParticipantAccountRepositoryTest {
    @Test fun officialCaseInsensitiveParticipantRoleStillLoadsOwnProfile() {
        for (role in listOf("peserta", "PESERTA", "Peserta")) {
            val transport = object : AttendanceTransport {
                override fun execute(request: AttendanceRequest): AttendanceResponse = when (request.path) {
                    "/users/me" -> AttendanceResponse(200, JSONObject().put("data", JSONObject().put("id", 17)
                        .put("user_type", role).put("name", "Peserta Sintetis")).toString())
                    else -> AttendanceResponse(503, "{}")
                }
            }
            assertEquals("Peserta Sintetis", ParticipantAccountRepository(transport).load().profile.getString("name"))
        }
    }

    @Test fun explicitNonParticipantRoleRemainsRejected() {
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest) = AttendanceResponse(200,
                JSONObject().put("data", JSONObject().put("id", 17).put("user_type", "MENTOR")).toString())
        }
        try { ParticipantAccountRepository(transport).load(); fail("Mentor must not gain participant access") }
        catch (error: AttendanceRepositoryException) { assertTrue(error.message!!.contains("hanya untuk akun peserta")) }
    }

    @Test fun httpFailuresKeepSafeActionableStatusInsteadOfCallingEveryErrorExpired() {
        for (status in listOf(401, 403, 429, 503)) {
            val transport = object : AttendanceTransport {
                override fun execute(request: AttendanceRequest) = AttendanceResponse(status,
                    "{\"message\":\"sensitive-provider-body-must-not-be-shown\"}")
            }
            try { ParticipantAccountRepository(transport).load(); fail("HTTP $status cannot produce a profile") }
            catch (error: AttendanceRepositoryException) {
                assertTrue("Expected safe HTTP $status diagnostic: ${error.message}", error.message!!.contains("HTTP $status"))
                assertFalse(error.message!!.contains("sensitive-provider-body"))
                if (status == 403) assertFalse("Forbidden is not proof of expiry", error.message!!.contains("kedaluwarsa"))
            }
        }
    }

    @Test fun verifiedProfileSurvivesAdditionalHomeReadFailure() {
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse = when (request.path) {
                "/users/me" -> AttendanceResponse(200, JSONObject().put("data", JSONObject().put("id", "fixture-own")
                    .put("user_type", "peserta").put("name", "Peserta Sintetis")).toString())
                else -> AttendanceResponse(503, "{}")
            }
        }
        val type = try { Class.forName("dev.kalane.maganghub.ParticipantAccountRepository") }
        catch (_: ClassNotFoundException) { fail("Account reads must isolate optional Home failure from the verified profile"); error("unreachable") }
        val repository = type.getDeclaredConstructor(AttendanceTransport::class.java).apply { isAccessible = true }.newInstance(transport)
        val snapshot = type.getMethod("load").invoke(repository)
        val profile = snapshot.javaClass.getMethod("getProfile").invoke(snapshot) as JSONObject
        assertEquals("Peserta Sintetis", profile.getString("name"))
        assertNull(snapshot.javaClass.getMethod("getHome").invoke(snapshot))
        assertTrue((snapshot.javaClass.getMethod("getHomeError").invoke(snapshot) as String).isNotBlank())
    }

    private fun fixture(path: String): AttendanceResponse = when (path) {
        "/users/me" -> AttendanceResponse(200, JSONObject().put("data", JSONObject().put("id", "fixture-own").put("user_type", "peserta")
            .put("internship_start_date", "2028-01-01").put("internship_end_date", "2028-03-31")).toString())
        "/users/me/home" -> AttendanceResponse(200, JSONObject().put("data", JSONObject().put("date", "2028-02-10")
            .put("has_attendance", true).put("is_scheduled_off_day", false).put("is_holiday", false)).toString())
        "/surveys", "/participant-absence-warnings/me", "/attendances", "/daily-logs" -> AttendanceResponse(200, "{\"data\":[]}")
        else -> AttendanceResponse(404, "{}")
    }

    @Test fun todayIsDeliveredBeforeWarningsAndMonthlyActivityAreRead() {
        val requested = java.util.Collections.synchronizedList(mutableListOf<String>())
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse { requested += request.path; return fixture(request.path) }
        }
        val early = mutableListOf<ParticipantAccount>()
        var requestedByThen = emptyList<String>()
        val account = ParticipantAccountRepository(transport).load { early += it; requestedByThen = requested.toList() }
        val today = early.single().home!!
        assertEquals(true, today.hasAttendance)
        assertEquals("2028-02-10", today.date)
        assertTrue("Unread details must be marked as pending, not as failed", today.detailsPending)
        assertEquals("Only what the card shows may be read first", listOf("/surveys", "/users/me", "/users/me/home"), requestedByThen.sorted())
        assertFalse(account.home!!.detailsPending)
        assertTrue(account.home!!.warningsKnown)
        assertEquals(0, account.home!!.revisionCount)
        assertEquals("The profile is read once per refresh", 1, requested.count { it == "/users/me" })
        assertEquals("One activity read per internship month", 2, requested.count { it == "/daily-logs" })
    }

    @Test fun readsOfTodayRunSideBySide() {
        val inFlight = java.util.concurrent.CountDownLatch(3)
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                if (request.path in setOf("/users/me", "/users/me/home", "/surveys")) {
                    inFlight.countDown()
                    assertTrue("${request.path} waited for another read", inFlight.await(5, java.util.concurrent.TimeUnit.SECONDS))
                }
                return fixture(request.path)
            }
        }
        assertEquals(true, ParticipantAccountRepository(transport).load().home!!.hasAttendance)
    }

    @Test fun nothingIsDeliveredWhenTheProfileIsRefused() {
        for (profile in listOf(AttendanceResponse(401, "{}"), AttendanceResponse(200, "{\"data\":{\"id\":17,\"user_type\":\"MENTOR\"}}"))) {
            val transport = object : AttendanceTransport {
                override fun execute(request: AttendanceRequest) = if (request.path == "/users/me") profile else fixture(request.path)
            }
            var delivered = false
            try { ParticipantAccountRepository(transport).load { delivered = true }; fail("A refused profile must fail") }
            catch (_: AttendanceRepositoryException) { }
            assertFalse("Home data must never appear before its owner is verified", delivered)
        }
    }

    @Test fun previousDetailsStayOnlyForTheSameAccountDateAndSession() {
        val warning = ParticipantWarning("w", "MONTHLY_ABSENCE", "2028-02-01", "2028-02-28", 3)
        val old = ParticipantHome("own", "2028-02-10", false, true, listOf(warning), 4, revisionCount = 2, oldestRevision = "2028-02-02", pendingCount = 1)
        val fresh = ParticipantHome("own", "2028-02-10", true, false, emptyList(), 4, hasAttendance = true, offDay = false, detailsPending = true)
        val merged = fresh.withDetailsOf(old)
        assertEquals(listOf(warning), merged.warnings)
        assertEquals(2, merged.revisionCount)
        assertEquals("Today's status always comes from the new answer", true, merged.hasAttendance)
        assertTrue(merged.underSupervision)
        assertFalse(merged.detailsPending)
        for (other in listOf(null, old.copy(accountId = "other"), old.copy(date = "2028-02-09"), old.copy(sessionVersion = 3), old.copy(detailsPending = true)))
            assertEquals(fresh, fresh.withDetailsOf(other))
    }
}

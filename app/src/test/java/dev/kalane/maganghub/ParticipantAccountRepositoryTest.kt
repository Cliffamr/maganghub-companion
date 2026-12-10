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
}

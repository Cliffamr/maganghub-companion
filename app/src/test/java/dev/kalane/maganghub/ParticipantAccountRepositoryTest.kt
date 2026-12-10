package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ParticipantAccountRepositoryTest {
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

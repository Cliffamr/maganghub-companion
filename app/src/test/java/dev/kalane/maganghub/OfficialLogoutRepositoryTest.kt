package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class OfficialLogoutRepositoryTest {
    private fun type(): Class<*> = try { Class.forName("dev.kalane.maganghub.OfficialLogoutRepository") }
        catch (_: ClassNotFoundException) { fail("Explicit participant logout must POST the official endpoint then disconnect locally even on HTTP failure"); error("unreachable") }

    @Test fun confirmedLogoutPostsExistingBearerThenDisconnectsEvenOnHttpFailure() {
        val events = mutableListOf<String>()
        val credential = SessionVault.Credentials("fixture-only-token", "")
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                assertEquals("/auth/logout", request.path)
                assertEquals("POST", request.method)
                assertEquals(credential, request.credentials)
                assertTrue(request.query.isEmpty())
                assertNull(request.body)
                events += "post"
                return AttendanceResponse(503, "fixture-not-a-server-revocation-proof")
            }
        }
        val cls = type()
        val constructor = cls.declaredConstructors.single { it.parameterCount == 5 }.apply { isAccessible = true }
        val repository = constructor.newInstance(null, transport, { 7L }, { credential }, { events += "disconnect"; Unit })
        val result = cls.getMethod("logout", Boolean::class.javaPrimitiveType).invoke(repository, true)
        assertEquals(listOf("post", "disconnect"), events)
        assertEquals(503, result.javaClass.getMethod("getHttpStatus").invoke(result))
        assertEquals(true, result.javaClass.getMethod("getLocalDisconnected").invoke(result))
    }
}

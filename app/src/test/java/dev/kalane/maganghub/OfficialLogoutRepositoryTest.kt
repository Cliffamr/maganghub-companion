package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class OfficialLogoutRepositoryTest {
    @Test fun unsafeAndUnconfirmedActionsNeverReachTransport() {
        var calls = 0
        var disconnected = false
        val cls = type()
        val constructor = cls.declaredConstructors.single { it.parameterCount == 5 }.apply { isAccessible = true }
        val transport = object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse { calls++; error("Unexpected transport") }
        }
        val repository = constructor.newInstance(null, transport, { 1L }, { null }, { disconnected = true; Unit })
        try { cls.getMethod("logout", Boolean::class.javaPrimitiveType).invoke(repository, false); fail("Missing consent accepted") }
        catch (error: java.lang.reflect.InvocationTargetException) { assertTrue(error.cause is IllegalArgumentException) }
        assertEquals(0, calls)
        assertFalse(disconnected)
        cls.getMethod("logout", Boolean::class.javaPrimitiveType).invoke(repository, true)
        assertTrue(disconnected)
        assertEquals(0, calls)
        val allowed = cls.getMethod("isAllowedSsoNavigation", String::class.java)
        val official = "https://account.kemnaker.go.id/auth/logout?continue=https%3A%2F%2Fmonev.maganghub.kemnaker.go.id%2Flogged-out"
        assertEquals(true, allowed.invoke(null, official))
        assertEquals(true, allowed.invoke(null, "https://monev.maganghub.kemnaker.go.id/logged-out"))
        listOf("http://account.kemnaker.go.id/auth/logout", "https://account.kemnaker.go.id.evil.invalid/auth/logout",
            "https://account.kemnaker.go.id:443/auth/logout", "https://x@account.kemnaker.go.id/auth/logout",
            "https://account.kemnaker.go.id/auth/logout?continue=https%3A%2F%2Fevil.invalid",
            official + "&continue=https://evil.invalid", official + "#redirect", "https://monev.maganghub.kemnaker.go.id/dashboard")
            .forEach { assertEquals(it, false, allowed.invoke(null, it)) }
    }

    @Test fun transportUncertaintyStillDisconnectsButReplacementLoginIsPreserved() {
        val cls = type()
        val constructor = cls.declaredConstructors.single { it.parameterCount == 5 }.apply { isAccessible = true }
        for (replace in listOf(false, true)) {
            var version = 1L
            var disconnected = false
            val credential = SessionVault.Credentials("fixture-only-token", "")
            val transport = object : AttendanceTransport {
                override fun execute(request: AttendanceRequest): AttendanceResponse {
                    if (replace) version++
                    throw AttendanceTransportException(true)
                }
            }
            val repository = constructor.newInstance(null, transport, { version }, { credential }, { disconnected = true; Unit })
            val result = cls.getMethod("logout", Boolean::class.javaPrimitiveType).invoke(repository, true)
            assertNull(result.javaClass.getMethod("getHttpStatus").invoke(result))
            assertEquals(!replace, disconnected)
            assertEquals(!replace, result.javaClass.getMethod("getLocalDisconnected").invoke(result))
            try { cls.getMethod("logout", Boolean::class.javaPrimitiveType).invoke(repository, true); fail("Duplicate logout allowed") }
            catch (error: java.lang.reflect.InvocationTargetException) { assertTrue(error.cause is IllegalStateException) }
        }
    }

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

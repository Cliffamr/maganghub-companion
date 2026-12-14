package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class RenewingTransportTest {
    private class Fake(private val replies: MutableList<AttendanceResponse>) : AttendanceTransport {
        val seen = mutableListOf<AttendanceRequest>()
        override fun execute(request: AttendanceRequest): AttendanceResponse { seen += request; return replies.removeAt(0) }
    }

    private fun get(token: String = "old") = AttendanceRequest("/users/me", "GET", credentials = SessionVault.Credentials(token, ""))
    private val reject = AttendanceResponse(401, "{}", true)
    private val ok = AttendanceResponse(200, "{\"data\":{}}", false)

    @Test fun rejectedGetIsRenewedAndRetriedOnceWithNewToken() {
        val fake = Fake(mutableListOf(reject, ok))
        var calls = 0
        val transport = RenewingTransport(fake) { rejected -> calls++; assertEquals("old", rejected); SessionVault.Credentials("new", "") }
        assertEquals(200, transport.execute(get()).status)
        assertEquals(1, calls)
        assertEquals(listOf("old", "new"), fake.seen.map { it.credentials!!.accessToken })
    }

    @Test fun secondRejectionIsReturnedWithoutLooping() {
        val fake = Fake(mutableListOf(reject, reject, ok))
        var calls = 0
        val transport = RenewingTransport(fake) { calls++; SessionVault.Credentials("new", "") }
        assertEquals(401, transport.execute(get()).status)
        assertEquals(1, calls)
        assertEquals(2, fake.seen.size)
    }

    @Test fun mutationsAreNeverRenewedOrRepeated() {
        for (method in listOf("POST", "PUT", "PATCH", "DELETE")) {
            val fake = Fake(mutableListOf(reject, ok))
            var calls = 0
            val transport = RenewingTransport(fake) { calls++; SessionVault.Credentials("new", "") }
            val response = transport.execute(AttendanceRequest("/x", method, credentials = SessionVault.Credentials("old", "")))
            assertEquals(method, 401, response.status)
            assertEquals(method, 0, calls)
            assertEquals(method, 1, fake.seen.size)
        }
    }

    @Test fun failedRenewalReturnsOriginalResponseWithoutRetry() {
        val fake = Fake(mutableListOf(reject, ok))
        assertEquals(401, RenewingTransport(fake) { null }.execute(get()).status)
        assertEquals(1, fake.seen.size)
        val thrown = Fake(mutableListOf(reject, ok))
        assertEquals(401, RenewingTransport(thrown) { error("boom") }.execute(get()).status)
        assertEquals(1, thrown.seen.size)
    }

    @Test fun unchangedTokenIsNotRetried() {
        val fake = Fake(mutableListOf(reject, ok))
        assertEquals(401, RenewingTransport(fake) { SessionVault.Credentials("old", "") }.execute(get()).status)
        assertEquals(1, fake.seen.size)
    }

    @Test fun successAndOtherErrorsDoNotTriggerRenewal() {
        for (status in listOf(200, 404, 429, 500)) {
            val fake = Fake(mutableListOf(AttendanceResponse(status, "{}", false)))
            var calls = 0
            RenewingTransport(fake) { calls++; null }.execute(get())
            assertEquals(status.toString(), 0, calls)
        }
    }

    @Test fun requestsWithoutTokenAreNotRenewed() {
        val fake = Fake(mutableListOf(reject))
        var calls = 0
        RenewingTransport(fake) { calls++; null }.execute(AttendanceRequest("/auth/refresh", "GET", credentials = SessionVault.Credentials("", "c=1")))
        RenewingTransport(Fake(mutableListOf(reject))) { calls++; null }.execute(AttendanceRequest("/x", "GET"))
        assertEquals(0, calls)
    }

    @Test fun rejectionPolicyAndMessage() {
        assertTrue(SessionRejectionPolicy.isRejected(401, false))
        assertTrue(SessionRejectionPolicy.isRejected(403, true))
        assertFalse(SessionRejectionPolicy.isRejected(403, false))
        assertFalse(SessionRejectionPolicy.isRejected(200, true))
        assertEquals("Dasar.", SessionRejectionPolicy.message("Dasar.", null))
        assertEquals("Dasar.", SessionRejectionPolicy.message("Dasar.", " "))
        assertEquals("Dasar. Penyebab pembaruan token: cookie hilang.", SessionRejectionPolicy.message("Dasar.", "cookie hilang"))
    }
}

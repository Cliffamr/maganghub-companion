package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class SessionFailurePolicyTest {
    private val hour = SessionFailurePolicy.REPEAT_MS

    @Test fun sameCauseIsRewrittenAtMostOncePerHour() {
        assertTrue(SessionFailurePolicy.shouldRecord(null, 0L, "KEY_MISSING", 1_000L))
        assertFalse(SessionFailurePolicy.shouldRecord("KEY_MISSING", 1_000L, "KEY_MISSING", 1_000L + hour - 1))
        assertTrue(SessionFailurePolicy.shouldRecord("KEY_MISSING", 1_000L, "KEY_MISSING", 1_000L + hour))
        assertTrue("A different cause is recorded at once", SessionFailurePolicy.shouldRecord("KEY_MISSING", 1_000L, "DECRYPT_FAILED", 1_001L))
        assertTrue("Clock going backwards", SessionFailurePolicy.shouldRecord("KEY_MISSING", 5_000L, "KEY_MISSING", 4_000L))
    }

    @Test fun parseAcceptsOnlyKnownCodes() {
        SessionFailure.values().forEach { assertEquals(it, SessionFailurePolicy.parse(it.name)) }
        assertNull(SessionFailurePolicy.parse("eyJ-secret-token"))
        assertNull(SessionFailurePolicy.parse(null))
        assertNull(SessionFailurePolicy.parse(""))
    }

    @Test fun descriptionShowsCauseStatusAndAgeOnly() {
        val now = 100_000_000L
        assertEquals("server menolak pembaruan token (HTTP 401), 5 menit lalu",
            SessionFailurePolicy.describe(SessionFailure.REFRESH_REJECTED, 401, now - 5 * 60_000, now))
        assertEquals("kunci enkripsi perangkat tidak tersedia, baru saja",
            SessionFailurePolicy.describe(SessionFailure.KEY_MISSING, 0, now - 1_000, now))
        assertEquals("cookie API resmi tidak ditemukan di WebView, 3 jam lalu",
            SessionFailurePolicy.describe(SessionFailure.NO_COOKIE, 0, now - 3 * 3_600_000L, now))
        assertEquals("sesi diputus dari aplikasi", SessionFailurePolicy.describe(SessionFailure.USER_DISCONNECT, 0, 0L, now))
        assertFalse("Status outside HTTP range is ignored", SessionFailurePolicy.describe(SessionFailure.NETWORK, 7, 0L, now).contains("HTTP"))
    }

    @Test fun everyLabelIsPlainAndFreeOfSecretsMarkers() {
        SessionFailure.values().forEach {
            assertTrue(it.name, it.label.isNotBlank() && it.label.length < 80)
            assertFalse(it.label.contains("eyJ"))
        }
        assertEquals("Labels must be unique", SessionFailure.values().size, SessionFailure.values().map { it.label }.toSet().size)
    }
}

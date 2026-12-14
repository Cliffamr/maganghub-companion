package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class SessionRestorePolicyTest {
    private val absent = SessionRestorePolicy.SessionState.ABSENT
    private val expired = SessionRestorePolicy.SessionState.EXPIRED
    private val healthy = SessionRestorePolicy.SessionState.HEALTHY

    @Test fun stateFollowsStoredSession() {
        assertEquals(absent, SessionRestorePolicy.stateOf(false, false))
        assertEquals(absent, SessionRestorePolicy.stateOf(false, true))
        assertEquals(expired, SessionRestorePolicy.stateOf(true, true))
        assertEquals(healthy, SessionRestorePolicy.stateOf(true, false))
    }

    @Test fun silentRestoreNeedsConsentDashboardAndAnUnhealthySession() {
        assertTrue(SessionRestorePolicy.shouldAttempt(true, true, absent, false))
        assertTrue(SessionRestorePolicy.shouldAttempt(true, true, expired, false))
        assertFalse("A healthy session is never replaced", SessionRestorePolicy.shouldAttempt(true, true, healthy, false))
        assertFalse("No consent", SessionRestorePolicy.shouldAttempt(false, true, absent, false))
        assertFalse("Not the official dashboard", SessionRestorePolicy.shouldAttempt(true, false, absent, false))
        assertFalse("Only one attempt per screen", SessionRestorePolicy.shouldAttempt(true, true, absent, true))
    }

    @Test fun onlyTheConsentingAccountIsAcceptedSilently() {
        val tag = SessionFailurePolicy.ownerTag("owner-1")
        assertTrue(SessionRestorePolicy.acceptOwner(true, tag, "owner-1"))
        assertFalse("Different account needs the explicit dialog", SessionRestorePolicy.acceptOwner(true, tag, "owner-2"))
        assertFalse(SessionRestorePolicy.acceptOwner(false, tag, "owner-1"))
        assertFalse(SessionRestorePolicy.acceptOwner(true, null, "owner-1"))
    }

    @Test fun ownerTagIsStableShortAndDoesNotContainTheId() {
        val tag = SessionFailurePolicy.ownerTag("owner-12345")
        assertEquals(tag, SessionFailurePolicy.ownerTag("owner-12345"))
        assertNotEquals(tag, SessionFailurePolicy.ownerTag("owner-12346"))
        assertEquals(32, tag.length)
        assertTrue(tag.matches(Regex("[0-9a-f]{32}")))
        assertFalse(tag.contains("12345"))
    }
}

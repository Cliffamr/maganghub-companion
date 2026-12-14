package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class SessionHealthPolicyTest {
    private fun jwt(exp: Long) = "eyJhbGciOiJub25lIn0." + Base64.getUrlEncoder().withoutPadding()
        .encodeToString(JSONObject().put("exp", exp).toString().toByteArray()) + ".fixture"

    @Test fun proactiveMarginRenewsEarlierButDefaultMarginIsUnchanged() {
        val token = jwt(1_000L + 900L)
        assertFalse(SessionTokenPolicy.needsRefresh(token, 1_000L))
        assertTrue(SessionTokenPolicy.needsRefresh(token, 1_000L, SessionHealthPolicy.PROACTIVE_MARGIN_SECONDS))
        assertFalse(SessionTokenPolicy.needsRefresh(jwt(1_000L + 1_801L), 1_000L, SessionHealthPolicy.PROACTIVE_MARGIN_SECONDS))
        assertFalse("Opaque tokens are never guessed", SessionTokenPolicy.needsRefresh("opaque", 1_000L, 1_800L))
        assertFalse("Negative margin is rejected", SessionTokenPolicy.needsRefresh(token, 1_000L, -1L))
    }

    @Test fun onlyFeaturesThatDependOnTheSessionKeepBackgroundCheckingAlive() {
        assertFalse(SessionHealthPolicy.wanted(false, false, false))
        assertTrue(SessionHealthPolicy.wanted(true, false, false))
        assertTrue(SessionHealthPolicy.wanted(false, true, false))
        assertTrue(SessionHealthPolicy.wanted(false, false, true))
    }

    @Test fun warnsOnlyWhenTheTokenIsExpiredAndCouldNotBeRenewed() {
        assertEquals(SessionHealthPolicy.Verdict.NONE, SessionHealthPolicy.verdict(false, false, true))
        assertEquals(SessionHealthPolicy.Verdict.HEALTHY, SessionHealthPolicy.verdict(true, true, false))
        assertEquals("A failed early attempt on a valid token only retries", SessionHealthPolicy.Verdict.RETRY_LATER, SessionHealthPolicy.verdict(true, false, false))
        assertEquals(SessionHealthPolicy.Verdict.WARN, SessionHealthPolicy.verdict(true, false, true))
    }

    @Test fun warningIsThrottledAndSurvivesClockGoingBackwards() {
        val six = SessionHealthPolicy.WARN_INTERVAL_MS
        assertTrue(SessionHealthPolicy.shouldPost(0L, 5_000L))
        assertFalse(SessionHealthPolicy.shouldPost(10_000L, 10_000L + six - 1))
        assertTrue(SessionHealthPolicy.shouldPost(10_000L, 10_000L + six))
        assertTrue(SessionHealthPolicy.shouldPost(10_000L, 9_000L))
    }
}

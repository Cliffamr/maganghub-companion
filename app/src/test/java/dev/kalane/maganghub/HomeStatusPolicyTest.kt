package dev.kalane.maganghub

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeStatusPolicyTest {
    private val today = "2028-02-10"
    private fun home(attended: Boolean? = false, off: Boolean? = false, survey: Boolean? = false, date: String = today) =
        ParticipantHome("own", date, false, true, emptyList(), 1, hasAttendance = attended, offDay = off, surveyBlocked = survey)
    private fun refreshing(cached: String, lifecycle: String = "ACTIVE", home: ParticipantHome? = null, clock: Boolean = true, date: String = today) =
        HomeStatusPolicy.resolve(true, cached, lifecycle, home, date, clock)
    private fun settled(home: ParticipantHome?, cached: String = "", lifecycle: String = "ACTIVE", clock: Boolean = true) =
        HomeStatusPolicy.resolve(false, cached, lifecycle, home, today, clock)

    @Test fun recordedDayStaysInViewWhileRefreshing() {
        assertEquals("complete", refreshing("complete"))
        assertEquals("off_day", refreshing("off_day", lifecycle = "UNKNOWN"))
        assertEquals("complete", refreshing("complete", home = home()))
        assertEquals("complete", refreshing("unknown", home = home(attended = true)))
    }

    @Test fun notFilledIsOnlyRepeatedWhileTheServerCheckIsFreshAndTheSurveyGateIsKnown() {
        assertEquals("pending", refreshing("pending", home = home()))
        assertEquals("survey", refreshing("pending", home = home(survey = true)))
        assertEquals("loading", refreshing("unknown", home = home()))
        assertEquals("loading", refreshing("pending"))
        assertEquals("loading", refreshing("pending", home = home(survey = null)))
        assertEquals("loading", refreshing("pending", home = home(date = "2028-02-09")))
        assertEquals("loading", refreshing("pending", lifecycle = "UNKNOWN", home = home()))
    }

    @Test fun nothingIsRememberedWithoutAServerClock() {
        for (cached in listOf("complete", "off_day", "pending")) {
            assertEquals("loading", refreshing(cached, home = home(attended = true), clock = false))
            assertEquals("loading", refreshing(cached, home = home(attended = true), date = ""))
            assertEquals("unknown", settled(null, cached, clock = false))
        }
    }

    @Test fun yesterdaysRecordNeverCountsForToday() {
        assertEquals("loading", refreshing("unknown", home = home(attended = true, date = "2028-02-09")))
        assertEquals("unknown", settled(home(attended = true, date = "2028-02-09")))
    }

    @Test fun lifecycleWinsOverRememberedStatus() {
        for ((lifecycle, status) in listOf("UPCOMING" to "upcoming", "INACTIVE" to "inactive")) {
            assertEquals(status, refreshing("pending", lifecycle, home()))
            assertEquals(status, settled(home(), lifecycle = lifecycle))
        }
    }

    @Test fun failedRefreshKeepsARecordedDayButNeverClaimsNotFilled() {
        assertEquals("complete", settled(null, "complete"))
        assertEquals("off_day", settled(null, "off_day"))
        assertEquals("unknown", settled(null, "pending"))
        assertEquals("unknown", settled(null, "unknown"))
        assertEquals("unknown", settled(null))
    }

    @Test fun freshAnswerDecidesOnceItIsThere() {
        assertEquals("pending", settled(home(), "complete"))
        assertEquals("complete", settled(home(attended = true)))
        assertEquals("off_day", settled(home(off = true)))
        assertEquals("survey", settled(home(survey = true), clock = false))
        assertEquals("unknown", settled(home(survey = null)))
        assertEquals("unknown", settled(home(attended = null)))
        assertEquals("unknown", settled(home(), clock = false))
        assertEquals("unknown", settled(home(), lifecycle = "UNKNOWN"))
    }

    @Test fun checkedLineSaysWhetherTheStatusWasConfirmedJustNow() {
        assertEquals("Dicek 13.05, sedang diperbarui…", HomeStatusPolicy.checkedLine("complete", "13.05", true, false))
        assertEquals("Dicek 13.07", HomeStatusPolicy.checkedLine("pending", "13.07", false, true))
        assertEquals("Dicek 13.05, belum bisa diperbarui", HomeStatusPolicy.checkedLine("off_day", "13.05", false, false))
        for (status in listOf("loading", "unknown", "upcoming", "inactive")) assertEquals("", HomeStatusPolicy.checkedLine(status, "13.05", true, true))
        assertEquals("", HomeStatusPolicy.checkedLine("complete", null, false, true))
    }
}

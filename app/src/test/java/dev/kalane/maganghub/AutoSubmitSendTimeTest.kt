package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AutoSubmitSendTimeTest {
    private val date = "2026-12-10"
    private val owner = "11111111-1111-4111-8111-111111111111"
    private val text = "a".repeat(100)

    private fun clock(hour: Int, minute: Int, second: Int = 0, zone: String = "Asia/Jakarta"): JSONObject {
        val zoned = ZonedDateTime.of(2026, 12, 10, hour, minute, second, 0, ZoneId.of(zone))
        return JSONObject().put("epoch_ms", zoned.toInstant().toEpochMilli()).put("timezone", zone).put("today", date)
    }

    private fun report(sendMinute: Int) = ScheduledReport(
        "33333333-3333-4333-8333-333333333333", date, owner, 7L, "22222222-2222-4222-8222-222222222222",
        text, text, text, "ARMED", "", sendMinute
    )

    private fun snapshot() = AttendanceSnapshot(
        date, JSONObject().put("id", owner), null, null,
        JSONObject().put("date", date).put("has_attendance", false).put("is_holiday", false).put("is_scheduled_off_day", false),
        false, true, "", 7L
    )

    @Test fun defaultStaysTwentyThreeHundredAndOldReportsKeepIt() {
        assertEquals(23 * 60, AutoSubmitPolicy.DEFAULT_SEND_MINUTE)
        val old = ScheduledReport("a", date, owner, 1L, "t", text, text, text, "ARMED", "")
        assertEquals(AutoSubmitPolicy.DEFAULT_SEND_MINUTE, old.sendMinute)
    }

    @Test fun onlyZeroToTwentyThreeFiftyIsSelectable() {
        assertTrue(AutoSubmitPolicy.validSendMinute(0))
        assertTrue(AutoSubmitPolicy.validSendMinute(8 * 60 + 15))
        assertTrue(AutoSubmitPolicy.validSendMinute(23 * 60 + 50))
        assertFalse(AutoSubmitPolicy.validSendMinute(23 * 60 + 51))
        assertFalse(AutoSubmitPolicy.validSendMinute(-1))
        assertFalse(AutoSubmitPolicy.validSendMinute(24 * 60))
    }

    @Test fun labelUsesTwoDigitsAndDot() {
        assertEquals("23.00", AutoSubmitPolicy.timeLabel(23 * 60))
        assertEquals("08.05", AutoSubmitPolicy.timeLabel(8 * 60 + 5))
        assertEquals("00.00", AutoSubmitPolicy.timeLabel(0))
        assertEquals("23.59", AutoSubmitPolicy.timeLabel(23 * 60 + 59))
    }

    @Test fun delayTargetsTheChosenMinuteOnTheServerDateOnly() {
        val morning = 8 * 60
        val ms = AutoSubmitPolicy.delay(clock(7, 0), date, morning)
        assertEquals(60L * 60L * 1000L, ms)
        assertNull("Chosen time already passed", AutoSubmitPolicy.delay(clock(8, 0), date, morning))
        assertNull("Later than chosen time", AutoSubmitPolicy.delay(clock(9, 30), date, morning))
        assertNull("Other date", AutoSubmitPolicy.delay(clock(7, 0), "2026-12-11", morning))
        assertNull("Out of range minute", AutoSubmitPolicy.delay(clock(7, 0), date, 23 * 60 + 55))
        assertNotNull("Two argument form still means 23.00", AutoSubmitPolicy.delay(clock(22, 59), date))
        assertNull(AutoSubmitPolicy.delay(clock(23, 0), date))
    }

    @Test fun delayUsesThePlacementZoneNotTheDeviceZone() {
        val wit = clock(7, 0, zone = "Asia/Jayapura")
        assertEquals(60L * 60L * 1000L, AutoSubmitPolicy.delay(wit, date, 8 * 60))
    }

    @Test fun dispatchWindowIsTenMinutesFromTheChosenTime() {
        val chosen = 8 * 60 + 30
        val r = report(chosen)
        assertFalse("One minute early", AutoSubmitPolicy.permits(r, snapshot(), clock(8, 29, 59), 7L))
        assertTrue(AutoSubmitPolicy.permits(r, snapshot(), clock(8, 30), 7L))
        assertTrue(AutoSubmitPolicy.permits(r, snapshot(), clock(8, 39, 59), 7L))
        assertFalse("Window closed", AutoSubmitPolicy.permits(r, snapshot(), clock(8, 40), 7L))
        assertFalse("The old 23.00 window is not valid for an 08.30 report", AutoSubmitPolicy.permits(r, snapshot(), clock(23, 0), 7L))
    }

    @Test fun defaultReportStillUsesTheTwentyThreeWindow() {
        val r = report(AutoSubmitPolicy.DEFAULT_SEND_MINUTE)
        assertTrue(AutoSubmitPolicy.permits(r, snapshot(), clock(23, 0), 7L))
        assertTrue(AutoSubmitPolicy.permits(r, snapshot(), clock(23, 9, 59), 7L))
        assertFalse(AutoSubmitPolicy.permits(r, snapshot(), clock(23, 10), 7L))
    }

    @Test fun lastSelectableTimeStillEndsBeforeMidnight() {
        val r = report(AutoSubmitPolicy.MAX_SEND_MINUTE)
        assertTrue(AutoSubmitPolicy.permits(r, snapshot(), clock(23, 59, 59), 7L))
    }

    @Test fun invalidStoredMinuteIsNeverPermitted() {
        assertFalse(AutoSubmitPolicy.permits(report(-5), snapshot(), clock(23, 0), 7L))
        assertFalse(AutoSubmitPolicy.permits(report(24 * 60 + 3), snapshot(), clock(23, 0), 7L))
    }
}

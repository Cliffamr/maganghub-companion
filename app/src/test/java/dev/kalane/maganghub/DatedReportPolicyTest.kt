package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DatedReportPolicyTest {
    private val today = "2026-12-30"
    private val text = "a".repeat(100)
    private val send = AutoSubmitPolicy.DEFAULT_SEND_MINUTE

    private fun dated(date: String, id: String = "44444444-4444-4444-8444-444444444444") = DatedReport(id, date, text, text, text)

    private val owner = "11111111-1111-4111-8111-111111111111"
    private fun approved(date: String = today, minute: Int = 20 * 60) = dated(date).copy(sendMinute = minute, approvedBy = owner)

    private fun asks(reports: List<DatedReport>, plan: ScheduledReport?, clock: JSONObject?, default: Int, last: String) =
        DatedReportPolicy.notice(reports, plan, clock, default, last, canSend = true) == DayNotice.APPROVE

    private fun plan(state: String, date: String = today, source: String = "44444444-4444-4444-8444-444444444444", message: String = "") = ScheduledReport(
        "33333333-3333-4333-8333-333333333333", date, "11111111-1111-4111-8111-111111111111", 7L, source,
        text, text, text, state, message, send)

    private fun clock(hour: Int, minute: Int = 0): JSONObject = JSONObject()
        .put("epoch_ms", ZonedDateTime.of(2026, 12, 30, hour, minute, 0, 0, ZoneId.of("Asia/Jakarta")).toInstant().toEpochMilli())
        .put("timezone", "Asia/Jakarta").put("today", today)

    @Test fun approvedLeaveArmsOnItsDateWithoutLocation() {
        val leave = approved().copy(activity = "", lesson = "", obstacles = "", leaveReason = text)
        assertTrue(DatedReportPolicy.valid(leave))
        assertFalse(DatedReportPolicy.valid(leave.copy(leaveReason = "")))
        assertEquals(leave, DatedReportPolicy.armable(listOf(leave), null, clock(19)))
        assertNull(DatedReportPolicy.armable(listOf(leave.copy(approvedBy = "")), null, clock(19)))
        assertEquals(DayNotice.SCHEDULED, DatedReportPolicy.notice(listOf(leave), null, clock(19), send, "", false))
    }

    @Test fun onlyTodayThroughTheLimitCanBeChosen() {
        assertTrue(DatedReportPolicy.selectable(today, today))
        assertTrue(DatedReportPolicy.selectable("2026-12-31", today))
        assertTrue(DatedReportPolicy.selectable("2027-02-28", today))
        assertFalse("Past date", DatedReportPolicy.selectable("2026-12-29", today))
        assertFalse("Beyond 60 days", DatedReportPolicy.selectable("2027-03-01", today))
        assertFalse("Server date unknown", DatedReportPolicy.selectable("2026-12-31", ""))
        assertFalse("Malformed", DatedReportPolicy.selectable("31-12-2026", today))
        assertFalse("Impossible date", DatedReportPolicy.selectable("2027-02-30", today))
    }

    @Test fun validReportNeedsNoNameButKeepsTheSameTextLimits() {
        assertTrue(DatedReportPolicy.valid(dated(today)))
        assertFalse(DatedReportPolicy.valid(dated(today).copy(activity = "a".repeat(99))))
        assertFalse(DatedReportPolicy.valid(dated(today).copy(obstacles = "a".repeat(5_001))))
        assertFalse(DatedReportPolicy.valid(dated("2026-13-01")))
        assertFalse(DatedReportPolicy.valid(dated(today, "bukan-uuid")))
    }

    @Test fun labelIsAReadableIndonesianDate() {
        assertEquals("Rabu, 30 Des 2026", DatedReportPolicy.label(today))
        assertEquals("", DatedReportPolicy.label("rusak"))
    }

    @Test fun statusSaysWhatStillHasToHappen() {
        assertEquals(DatedState.PENDING, DatedReportPolicy.state(dated(today), today, null, send))
        assertEquals("Written without an approval, for example by an older version", DatedState.PENDING,
            DatedReportPolicy.state(dated("2026-12-31"), today, null, send))
        assertEquals(DatedState.LATER, DatedReportPolicy.state(approved("2026-12-31"), today, null, send))
        assertEquals("Approved beforehand, not set for sending yet", DatedState.APPROVED,
            DatedReportPolicy.state(approved(), today, null, send, minuteNow = 8 * 60))
        assertEquals(DatedState.TOO_LATE, DatedReportPolicy.state(approved(), today, null, send, minuteNow = 20 * 60))
        assertEquals(DatedState.MISSED, DatedReportPolicy.state(dated("2026-12-29"), today, null, send))
        assertEquals(DatedState.UNKNOWN, DatedReportPolicy.state(dated(today), "", null, send))
        assertEquals(DatedState.APPROVED, DatedReportPolicy.state(dated(today), today, plan("ARMED"), send))
        assertEquals(DatedState.UNCERTAIN, DatedReportPolicy.state(dated("2026-12-29"), today, plan("UNCERTAIN", "2026-12-29"), send))
        assertEquals("Too late to approve is never shown as still possible", DatedState.TOO_LATE,
            DatedReportPolicy.state(dated(today), today, null, send, minuteNow = send))
        assertEquals("A cancelled approval can be given again", DatedState.PENDING,
            DatedReportPolicy.state(dated(today), today, plan("CANCELLED"), send))
        assertEquals("Another source's plan says nothing about this report", DatedState.PENDING,
            DatedReportPolicy.state(dated(today), today, plan("ARMED", source = "22222222-2222-4222-8222-222222222222"), send))
    }

    @Test fun reminderOpensSixHoursBeforeSendingAndNeverAfter() {
        assertEquals(17 * 60, DatedReportPolicy.remindFrom(send))
        assertEquals("Morning send is reminded from 07.00", 7 * 60, DatedReportPolicy.remindFrom(8 * 60 + 30))
        assertEquals("Very early send still gets one hour", 5 * 60, DatedReportPolicy.remindFrom(6 * 60))
        assertEquals(0, DatedReportPolicy.remindFrom(0))
        val reports = listOf(dated(today))
        assertFalse(asks(reports, null, clock(16, 59), send, ""))
        assertTrue(asks(reports, null, clock(17), send, ""))
        assertTrue(asks(reports, null, clock(22, 59), send, ""))
        assertFalse(asks(reports, null, clock(23), send, ""))
    }

    @Test fun reminderIsOncePerDateAndOnlyWhileApprovalIsMissing() {
        val reports = listOf(dated(today))
        assertFalse("Already reminded", asks(reports, null, clock(18), send, today))
        assertTrue("Yesterday's reminder does not count", asks(reports, null, clock(18), send, "2026-12-29"))
        assertFalse("No clock, no guess", asks(reports, null, null, send, ""))
        assertFalse("Nothing written for today", asks(listOf(dated("2026-12-31")), null, clock(18), send, ""))
        for (state in listOf("ARMED", "CLAIMED", "SENT", "UNCERTAIN", "SKIPPED"))
            assertFalse(state, asks(reports, plan(state), clock(18), send, ""))
        for (state in listOf("CANCELLED", "FAILED"))
            assertTrue(state, asks(reports, plan(state), clock(18), send, ""))
        assertTrue("Yesterday's result does not cover today",
            asks(reports, plan("UNCERTAIN", "2026-12-29"), clock(18), send, ""))
    }

    @Test fun ownSendTimeWinsOverTheDefaultUntilApprovalFixesIt() {
        val evening = dated(today).copy(sendMinute = 20 * 60, source = "Rapat")
        assertEquals(20 * 60, DatedReportPolicy.sendMinute(evening, null, send))
        assertEquals("No own time follows the default", send, DatedReportPolicy.sendMinute(dated(today), null, send))
        assertEquals("The approved time is the one sent", send, DatedReportPolicy.sendMinute(evening, plan("ARMED"), 8 * 60))
        assertEquals(DatedState.TOO_LATE, DatedReportPolicy.state(evening, today, null, send, minuteNow = 20 * 60))
        assertEquals(DatedState.PENDING, DatedReportPolicy.state(evening, today, null, 8 * 60, minuteNow = 19 * 60))
        assertFalse(asks(listOf(evening), null, clock(13, 59), send, ""))
        assertTrue("Reminder follows the report's own time", asks(listOf(evening), null, clock(14), send, ""))
        assertFalse(asks(listOf(evening), null, clock(20), send, ""))
        assertTrue(DatedReportPolicy.valid(evening))
        assertFalse(DatedReportPolicy.valid(evening.copy(sendMinute = AutoSubmitPolicy.MAX_SEND_MINUTE + 1)))
        assertFalse(DatedReportPolicy.valid(evening.copy(source = "a".repeat(81))))
    }

    @Test fun anApprovalNamesItsAccountAndItsTime() {
        assertTrue(DatedReportPolicy.valid(approved()))
        assertFalse("The default time may change later", DatedReportPolicy.valid(dated(today).copy(approvedBy = owner)))
        assertFalse(DatedReportPolicy.valid(approved().copy(approvedBy = "seseorang")))
    }

    @Test fun approvedReportIsSetForSendingOnlyOnItsOwnDate() {
        val reports = listOf(approved("2026-12-29"), approved(), approved("2026-12-31"))
        assertEquals(today, DatedReportPolicy.armable(reports, null, clock(0))?.date)
        assertEquals("A late wake-up still fits the send window", today, DatedReportPolicy.armable(reports, null, clock(20, 9))?.date)
        assertNull("The window has closed", DatedReportPolicy.armable(reports, null, clock(20, 10)))
        assertNull("No clock, no guess", DatedReportPolicy.armable(reports, null, null))
        assertNull("Today was never approved", DatedReportPolicy.armable(listOf(dated(today), approved("2026-12-31")), null, clock(8)))
        for (state in listOf("ARMED", "CLAIMED", "SENT", "UNCERTAIN"))
            assertNull(state, DatedReportPolicy.armable(reports, plan(state), clock(8)))
        assertNotNull("A technical stop is set again", DatedReportPolicy.armable(reports, plan("CANCELLED"), clock(8)))
        for (state in listOf("ARMED", "SENT", "UNCERTAIN", "FAILED"))
            assertNotNull("Yesterday $state", DatedReportPolicy.armable(reports, plan(state, "2026-12-29"), clock(0, 1)))
        assertNull("A send from before midnight may still report back", DatedReportPolicy.armable(reports, plan("CLAIMED", "2026-12-29"), clock(0, 9)))
        assertNotNull(DatedReportPolicy.armable(reports, plan("CLAIMED", "2026-12-29"), clock(0, 10)))
    }

    @Test fun onTheDayTheUserIsToldOnceThatAnApprovedReportWillBeSent() {
        val reports = listOf(approved())
        fun notice(plan: ScheduledReport?, clock: JSONObject?, last: String = "", canSend: Boolean = true) =
            DatedReportPolicy.notice(reports, plan, clock, send, last, canSend)
        assertNull("Too early", notice(null, clock(13, 59)))
        assertEquals(DayNotice.SCHEDULED, notice(null, clock(14)))
        assertEquals(DayNotice.SCHEDULED, notice(plan("ARMED").copy(sendMinute = 20 * 60), clock(14)))
        assertEquals("Says what is missing instead of promising a send", DayNotice.BLOCKED, notice(null, clock(14), canSend = false))
        assertNull("Once per date", notice(null, clock(15), last = today))
        assertNull("Nothing left to change", notice(null, clock(20)))
        for (state in listOf("CLAIMED", "SENT", "UNCERTAIN")) assertNull(state, notice(plan(state).copy(sendMinute = 20 * 60), clock(14)))
    }

    @Test fun phoneWakesAnHourBeforeTheNextApprovedSendButNotBeforeItsDate() {
        val hour = 3_600_000L
        assertEquals(11 * hour, DatedReportPolicy.wakeDelay(listOf(approved()), clock(8)))
        assertEquals("The nearest one first", 11 * hour, DatedReportPolicy.wakeDelay(listOf(approved("2027-01-02"), approved()), clock(8)))
        assertEquals("Past the wake-up of today, so tomorrow's", 23 * hour + hour / 2,
            DatedReportPolicy.wakeDelay(listOf(approved(), approved("2026-12-31")), clock(19, 30)))
        assertEquals("Midnight sends wake at the start of the date", 4 * hour,
            DatedReportPolicy.wakeDelay(listOf(approved("2026-12-31", 30)), clock(20)))
        assertNull("Nothing approved", DatedReportPolicy.wakeDelay(listOf(dated("2026-12-31")), clock(8)))
        assertNull(DatedReportPolicy.wakeDelay(listOf(approved("2026-12-31")), null))
    }

    @Test fun onlyAnExistingApprovalMayStartInsideTheWindow() {
        assertEquals(60_000L, AutoSubmitPolicy.startDelay(clock(19, 59), today, 20 * 60))
        assertEquals(0L, AutoSubmitPolicy.startDelay(clock(20, 0), today, 20 * 60))
        assertEquals(0L, AutoSubmitPolicy.startDelay(clock(20, 9), today, 20 * 60))
        assertNull(AutoSubmitPolicy.startDelay(clock(20, 10), today, 20 * 60))
        assertNull("Another date", AutoSubmitPolicy.startDelay(clock(20, 0), "2026-12-31", 20 * 60))
        assertNull(AutoSubmitPolicy.startDelay(null, today, 20 * 60))
        assertNull("A new approval is always before the send time", AutoSubmitPolicy.delay(clock(20, 0), today, 20 * 60))
    }

    @Test fun uncertainResultBlocksOnlyItsOwnDate() {
        assertFalse(DatedReportPolicy.blocksNewPlan(null, today))
        assertTrue(DatedReportPolicy.blocksNewPlan(plan("ARMED"), today))
        assertFalse("One that never ran cannot be sent any more", DatedReportPolicy.blocksNewPlan(plan("ARMED", "2026-12-29"), today))
        assertTrue("A send in progress always blocks", DatedReportPolicy.blocksNewPlan(plan("CLAIMED", "2026-12-29"), today))
        assertTrue(DatedReportPolicy.blocksNewPlan(plan("UNCERTAIN"), today))
        assertFalse(DatedReportPolicy.blocksNewPlan(plan("UNCERTAIN", "2026-12-29"), today))
        assertTrue("Unknown server date stays closed", DatedReportPolicy.blocksNewPlan(plan("UNCERTAIN", "2026-12-29"), ""))
        for (state in listOf("CANCELLED", "FAILED", "SKIPPED", "SENT")) assertFalse(state, DatedReportPolicy.blocksNewPlan(plan(state), today))
    }
}

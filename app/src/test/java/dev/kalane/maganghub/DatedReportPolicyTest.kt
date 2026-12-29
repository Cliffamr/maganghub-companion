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

    private fun plan(state: String, date: String = today, source: String = "44444444-4444-4444-8444-444444444444", message: String = "") = ScheduledReport(
        "33333333-3333-4333-8333-333333333333", date, "11111111-1111-4111-8111-111111111111", 7L, source,
        text, text, text, state, message, send)

    private fun clock(hour: Int, minute: Int = 0): JSONObject = JSONObject()
        .put("epoch_ms", ZonedDateTime.of(2026, 12, 30, hour, minute, 0, 0, ZoneId.of("Asia/Jakarta")).toInstant().toEpochMilli())
        .put("timezone", "Asia/Jakarta").put("today", today)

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
        assertEquals("ketuk untuk menyetujui", DatedReportPolicy.status(dated(today), today, null, send))
        assertEquals("diingatkan pada harinya", DatedReportPolicy.status(dated("2026-12-31"), today, null, send))
        assertEquals("sudah lewat, tidak terkirim", DatedReportPolicy.status(dated("2026-12-29"), today, null, send))
        assertEquals("menunggu waktu server", DatedReportPolicy.status(dated(today), "", null, send))
        assertEquals("sudah disetujui, dikirim otomatis", DatedReportPolicy.status(dated(today), today, plan("ARMED"), send))
        assertEquals("hasil belum pasti, periksa riwayat", DatedReportPolicy.status(dated("2026-12-29"), today, plan("UNCERTAIN", "2026-12-29"), send))
        assertEquals("Too late to approve is never shown as still possible", "jam kirim sudah lewat",
            DatedReportPolicy.status(dated(today), today, null, send, minuteNow = send))
        assertEquals("A cancelled approval can be given again", "ketuk untuk menyetujui",
            DatedReportPolicy.status(dated(today), today, plan("CANCELLED"), send))
        assertEquals("Another source's plan says nothing about this report", "ketuk untuk menyetujui",
            DatedReportPolicy.status(dated(today), today, plan("ARMED", source = "22222222-2222-4222-8222-222222222222"), send))
    }

    @Test fun reminderOpensSixHoursBeforeSendingAndNeverAfter() {
        assertEquals(17 * 60, DatedReportPolicy.remindFrom(send))
        assertEquals("Morning send is reminded from 07.00", 7 * 60, DatedReportPolicy.remindFrom(8 * 60 + 30))
        assertEquals("Very early send still gets one hour", 5 * 60, DatedReportPolicy.remindFrom(6 * 60))
        assertEquals(0, DatedReportPolicy.remindFrom(0))
        val reports = listOf(dated(today))
        assertFalse(DatedReportPolicy.remindNow(reports, null, clock(16, 59), send, ""))
        assertTrue(DatedReportPolicy.remindNow(reports, null, clock(17), send, ""))
        assertTrue(DatedReportPolicy.remindNow(reports, null, clock(22, 59), send, ""))
        assertFalse(DatedReportPolicy.remindNow(reports, null, clock(23), send, ""))
    }

    @Test fun reminderIsOncePerDateAndOnlyWhileApprovalIsMissing() {
        val reports = listOf(dated(today))
        assertFalse("Already reminded", DatedReportPolicy.remindNow(reports, null, clock(18), send, today))
        assertTrue("Yesterday's reminder does not count", DatedReportPolicy.remindNow(reports, null, clock(18), send, "2026-12-29"))
        assertFalse("No clock, no guess", DatedReportPolicy.remindNow(reports, null, null, send, ""))
        assertFalse("Nothing written for today", DatedReportPolicy.remindNow(listOf(dated("2026-12-31")), null, clock(18), send, ""))
        for (state in listOf("ARMED", "CLAIMED", "SENT", "UNCERTAIN", "SKIPPED"))
            assertFalse(state, DatedReportPolicy.remindNow(reports, plan(state), clock(18), send, ""))
        for (state in listOf("CANCELLED", "FAILED"))
            assertTrue(state, DatedReportPolicy.remindNow(reports, plan(state), clock(18), send, ""))
        assertTrue("Yesterday's result does not cover today",
            DatedReportPolicy.remindNow(reports, plan("UNCERTAIN", "2026-12-29"), clock(18), send, ""))
    }

    @Test fun ownSendTimeWinsOverTheDefaultUntilApprovalFixesIt() {
        val evening = dated(today).copy(sendMinute = 20 * 60, source = "Rapat")
        assertEquals(20 * 60, DatedReportPolicy.sendMinute(evening, null, send))
        assertEquals("No own time follows the default", send, DatedReportPolicy.sendMinute(dated(today), null, send))
        assertEquals("The approved time is the one sent", send, DatedReportPolicy.sendMinute(evening, plan("ARMED"), 8 * 60))
        assertEquals("jam kirim sudah lewat", DatedReportPolicy.status(evening, today, null, send, minuteNow = 20 * 60))
        assertEquals("ketuk untuk menyetujui", DatedReportPolicy.status(evening, today, null, 8 * 60, minuteNow = 19 * 60))
        assertFalse(DatedReportPolicy.remindNow(listOf(evening), null, clock(13, 59), send, ""))
        assertTrue("Reminder follows the report's own time", DatedReportPolicy.remindNow(listOf(evening), null, clock(14), send, ""))
        assertFalse(DatedReportPolicy.remindNow(listOf(evening), null, clock(20), send, ""))
        assertTrue(DatedReportPolicy.valid(evening))
        assertFalse(DatedReportPolicy.valid(evening.copy(sendMinute = AutoSubmitPolicy.MAX_SEND_MINUTE + 1)))
        assertFalse(DatedReportPolicy.valid(evening.copy(source = "a".repeat(81))))
    }

    @Test fun uncertainResultBlocksOnlyItsOwnDate() {
        assertFalse(DatedReportPolicy.blocksNewPlan(null, today))
        assertTrue(DatedReportPolicy.blocksNewPlan(plan("ARMED"), today))
        assertTrue("A send in progress always blocks", DatedReportPolicy.blocksNewPlan(plan("CLAIMED", "2026-12-29"), today))
        assertTrue(DatedReportPolicy.blocksNewPlan(plan("UNCERTAIN"), today))
        assertFalse(DatedReportPolicy.blocksNewPlan(plan("UNCERTAIN", "2026-12-29"), today))
        assertTrue("Unknown server date stays closed", DatedReportPolicy.blocksNewPlan(plan("UNCERTAIN", "2026-12-29"), ""))
        for (state in listOf("CANCELLED", "FAILED", "SKIPPED", "SENT")) assertFalse(state, DatedReportPolicy.blocksNewPlan(plan(state), today))
    }
}

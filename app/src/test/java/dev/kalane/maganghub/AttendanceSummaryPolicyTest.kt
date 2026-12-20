package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AttendanceSummaryPolicyTest {
    private fun day(date: String, status: String, approval: String = "", log: String = "") = AttendanceDay(date, status, log, "", approval)

    @Test fun countsEachOfficialStatusOnceAndIgnoresTheFuture() {
        val days = listOf(
            day("2026-12-01", "PRESENT", "APPROVED"),
            day("2026-12-02", "ON_LEAVE", "APPROVED"),
            day("2026-12-03", "ABSENT"),
            day("2026-12-04", "PRESENT", "SUBMITTED", "COMPLETED"),
            day("2026-12-07", "PRESENT", "SUBMITTED", "NEEDS_REVISION"),
            day("2026-12-08", "PRESENT", "REJECTED"),
            day("2026-12-09", "PRESENT", "SUBMITTED", "REVISION_SUBMITTED"),
            day("2026-12-20", "PRESENT", "APPROVED")
        )
        val summary = AttendanceSummaryPolicy.summarize(
            LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-31"), LocalDate.parse("2026-12-10"), days,
            holidays = setOf("2026-12-10"), offDayNames = setOf("SATURDAY", "SUNDAY")
        )
        assertEquals(1, summary.approved)
        assertEquals(1, summary.approvedLeave)
        assertEquals(1, summary.absent)
        assertEquals("completed log and resubmitted revision both wait for review", 2, summary.waiting)
        assertEquals(1, summary.needsRevision)
        assertEquals(1, summary.rejected)
        assertEquals("2026-12-05 and 06 are weekend, 2026-12-10 is a holiday", 3, summary.dayOff)
        assertEquals("No record up to today is shown as not filled, never as absent", 0, summary.notFilled)
        assertEquals("Only days 1..10 count; the approved log on the 20th is the future", 10, summary.counted)
    }

    @Test fun streakCountsTrailingApprovedWorkDays() {
        fun streak(today: String, vararg days: AttendanceDay) = AttendanceSummaryPolicy.summarize(
            LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-31"), LocalDate.parse(today), days.toList(),
            holidays = setOf("2026-12-08"), offDayNames = setOf("SATURDAY", "SUNDAY")
        ).streak
        val run = arrayOf(day("2026-12-01", "PRESENT", "REJECTED"), day("2026-12-02", "PRESENT", "APPROVED"),
            day("2026-12-03", "ON_LEAVE", "APPROVED"), day("2026-12-04", "PRESENT", "APPROVED"),
            day("2026-12-07", "PRESENT", "APPROVED"), day("2026-12-09", "PRESENT", "APPROVED"))
        assertEquals("Rejection on the 1st resets; weekend and the 8th holiday do not break it", 5, streak("2026-12-09", *run))
        assertEquals("An unfilled today is not over yet", 5, streak("2026-12-10", *run))
        assertEquals("A missed past day breaks the run", 0, streak("2026-12-11", *run))
        assertEquals("Today waiting for review neither adds nor breaks", 5, streak("2026-12-10", *run, day("2026-12-10", "PRESENT", "SUBMITTED", "COMPLETED")))
        assertEquals("A past day still waiting is not approved yet, so only the 11th counts", 1,
            streak("2026-12-11", *run, day("2026-12-10", "PRESENT", "SUBMITTED", "COMPLETED"), day("2026-12-11", "PRESENT", "APPROVED")))
    }

    @Test fun missingRecordIsNotFilledNotAbsent() {
        val summary = AttendanceSummaryPolicy.summarize(
            LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-03"), LocalDate.parse("2026-12-03"), emptyList(), emptySet(), emptySet()
        )
        assertEquals(3, summary.notFilled)
        assertEquals(0, summary.absent)
    }

    @Test fun snapshotThatDoesNotDescribeAPeriodProducesNoNumbers() {
        val profile = JSONObject().put("off_days", JSONArray(listOf("sunday")))
        fun snap(periods: List<AttendancePeriod>, index: Int, today: String) =
            AttendanceHistorySnapshot(periods, index, profile, today, emptyList(), emptySet(), 1L)
        val ok = AttendanceSummaryPolicy.fromSnapshot(snap(listOf(AttendancePeriod("2026-12-01", "2026-12-31")), 0, "2026-12-07"))
        assertNotNull(ok)
        assertEquals("Off-day names are case-insensitive: Sunday 2026-12-06", 1, ok!!.dayOff)
        assertNull(AttendanceSummaryPolicy.fromSnapshot(snap(emptyList(), 0, "2026-12-07")))
        assertNull(AttendanceSummaryPolicy.fromSnapshot(snap(listOf(AttendancePeriod("2026-12-01", "2026-12-31")), 3, "2026-12-07")))
        assertNull(AttendanceSummaryPolicy.fromSnapshot(snap(listOf(AttendancePeriod("2026-12-31", "2026-12-01")), 0, "2026-12-07")))
        assertNull(AttendanceSummaryPolicy.fromSnapshot(snap(listOf(AttendancePeriod("2026-12-01", "2026-12-31")), 0, "not-a-date")))
        assertNull("Today before the period start is not summarized", AttendanceSummaryPolicy.fromSnapshot(snap(listOf(AttendancePeriod("2026-12-10", "2026-12-31")), 0, "2026-12-01")))
    }
}

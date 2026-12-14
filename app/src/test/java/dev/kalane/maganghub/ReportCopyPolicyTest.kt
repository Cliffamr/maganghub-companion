package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class ReportCopyPolicyTest {
    private fun day(date: String, status: String = "PRESENT", log: String = "COMPLETED") = AttendanceDay(date, status, log, "", "")

    @Test fun picksTheLatestEarlierFinishedReport() {
        val days = listOf(day("2026-12-01"), day("2026-12-03"), day("2026-12-04", log = "DRAFT"), day("2026-12-05", "DAYOFF", ""), day("2026-12-09"))
        assertEquals("Draft, day off and the later day are skipped", "2026-12-03", ReportCopyPolicy.latestEarlier(days, "2026-12-08"))
        assertEquals("2026-12-09", ReportCopyPolicy.latestEarlier(days, "2026-12-10"))
    }

    @Test fun neverReturnsTheTargetDayOrAnythingWhenThereIsNothing() {
        assertNull(ReportCopyPolicy.latestEarlier(listOf(day("2026-12-08")), "2026-12-08"))
        assertNull(ReportCopyPolicy.latestEarlier(emptyList(), "2026-12-08"))
        assertNull(ReportCopyPolicy.latestEarlier(listOf(day("2026-12-01")), "bad-date"))
        assertNull(ReportCopyPolicy.latestEarlier(listOf(day("2026-12-01", "ABSENT", "COMPLETED"), day("2026-12-02", log = "")), "2026-12-08"))
        assertNull(ReportCopyPolicy.latestEarlier(listOf(day("garbage")), "2026-12-08"))
    }
}

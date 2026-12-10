package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class AttendanceHistoryPolicyTest {
    private fun singleton(name: String): Any {
        val type = try { Class.forName("dev.kalane.maganghub.$name") }
        catch (_: ClassNotFoundException) { fail("$name is not implemented"); error("missing") }
        return type.getField("INSTANCE").get(null)
    }
    private fun ranges(start: String, end: String): List<*> {
        val target = singleton("AttendanceHistoryPolicy")
        return target.javaClass.getMethod("periods", String::class.java, String::class.java).invoke(target, start, end) as List<*>
    }
    private fun field(value: Any, name: String): String = value.javaClass.getMethod("get$name").invoke(value) as String
    private fun state(status: String, approval: String, log: String): Any {
        val target = singleton("AttendancePresentation")
        return target.javaClass.getMethod("status", String::class.java, String::class.java, String::class.java).invoke(target, status, approval, log)
    }
    @Test fun officialPeriodStartsAtInternshipDayAndCrossesCalendarMonths() {
        val result = ranges("2026-11-16T00:00:00.000Z", "2027-02-15")
        assertEquals(3, result.size)
        assertEquals("2026-11-16", field(result[0]!!, "Start"))
        assertEquals("2026-12-15", field(result[0]!!, "End"))
        assertEquals("2026-12-16", field(result[1]!!, "Start"))
        assertEquals("2027-02-15", field(result.last()!!, "End"))
    }
    @Test fun monthEndUsesOriginalAnchorAndLastPeriodIsClipped() {
        val result = ranges("2026-01-31", "2026-04-04")
        assertEquals("2026-02-27", field(result[0]!!, "End"))
        assertEquals("2026-02-28", field(result[1]!!, "Start"))
        assertEquals("2026-03-30", field(result[1]!!, "End"))
        assertEquals("2026-03-31", field(result[2]!!, "Start"))
        assertEquals("2026-04-04", field(result[2]!!, "End"))
        assertTrue(ranges("2026-02-30", "2026-03-10").isEmpty())
        assertTrue(ranges("2026-12-01bad", "2026-12-31").isEmpty())
    }
    @Test fun approvalAndLogStateAreSeparateWithOfficialMarkerPrecedence() {
        assertEquals("pending", field(state("PRESENT", "APPROVED", "COMPLETED"), "Key"))
        assertEquals("Menunggu Persetujuan", field(state("PRESENT", "SUBMITTED", "COMPLETED"), "Label"))
        assertEquals("check", field(state("PRESENT", "APPROVED", ""), "Marker"))
        assertEquals("approvedLeave", field(state("ON_LEAVE", "APPROVED", ""), "Key"))
        assertEquals("revision", field(state("PRESENT", "APPROVED", "NEEDS_REVISION"), "Key"))
        assertEquals("rejected", field(state("PRESENT", "REJECTED", ""), "Key"))
        assertEquals("holiday", field(state("DAYOFF", "", ""), "Key"))
        assertEquals("empty", field(state("", "", ""), "Key"))
    }
}

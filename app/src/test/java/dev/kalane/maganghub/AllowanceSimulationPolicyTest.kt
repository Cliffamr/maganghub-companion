package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AllowanceSimulationPolicyTest {
    private val weekend = setOf("SATURDAY", "SUNDAY")
    private fun day(date: String, status: String, approval: String = "", log: String = "") = AttendanceDay(date, status, log, "", approval)
    private fun approved(date: String) = day(date, "PRESENT", "APPROVED")
    private fun leave(date: String, approval: String = "APPROVED") = day(date, "ON_LEAVE", approval)
    /** 1-14 December 2026: ten weekdays. */
    private fun basis(today: String, vararg days: AttendanceDay, holidays: Set<String> = emptySet()) = AllowanceSimulationPolicy.basis(
        LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-14"), LocalDate.parse(today), days.toList(), holidays, weekend)!!

    @Test fun everyWorkingDayLandsInExactlyOneGroup() {
        val result = basis("2026-12-09", approved("2026-12-01"), leave("2026-12-02"), day("2026-12-03", "ABSENT"),
            day("2026-12-04", "PRESENT", "REJECTED"), day("2026-12-08", "PRESENT", "SUBMITTED", "COMPLETED"), holidays = setOf("2026-12-10"))
        assertEquals("ten weekdays minus one holiday", 9, result.total)
        assertEquals(2, result.paid)
        assertEquals(1, result.waiting)
        assertEquals("today, the 11th and the 14th", 3, result.remaining)
        assertEquals(listOf(AllowanceCut("Tidak hadir", 1), AllowanceCut("Kehadiran ditolak", 1), AllowanceCut("Tidak diisi", 1)), result.cuts)
        assertEquals(result.total, result.payable + result.unpaid)
    }

    @Test fun leaveIsPaidForThreeDaysAndCutFromTheFourth() {
        val four = basis("2026-12-20", leave("2026-12-01"), leave("2026-12-02"), leave("2026-12-03"), leave("2026-12-04"),
            *listOf("07", "08", "09", "10", "11", "14").map { approved("2026-12-$it") }.toTypedArray())
        assertEquals(9, four.paid)
        assertEquals(listOf(AllowanceCut(AllowanceSimulationPolicy.LEAVE_CUT, 1)), four.cuts)
        // Leave that still waits for the mentor uses the same three days.
        val waiting = basis("2026-12-04", leave("2026-12-01"), leave("2026-12-02"), leave("2026-12-03", "SUBMITTED"), leave("2026-12-04", "SUBMITTED"))
        assertEquals(2, waiting.paid); assertEquals(1, waiting.waiting)
        assertEquals(listOf(AllowanceCut(AllowanceSimulationPolicy.LEAVE_CUT, 1)), waiting.cuts)
        assertEquals(10, waiting.payable + waiting.unpaid)
    }

    @Test fun officialDayOffIsNotAWorkingDay() {
        assertEquals(9, basis("2026-12-01", day("2026-12-02", "DAYOFF")).total)
    }

    @Test fun missingOffDaysGiveNoNumberInsteadOfAWrongOne() {
        val periods = listOf(AttendancePeriod("2026-12-01", "2026-12-14"))
        fun of(profile: JSONObject) = AllowanceSimulationPolicy.basis(AttendanceHistorySnapshot(periods, 0, profile, "2026-12-01", emptyList(), emptySet(), 0))
        assertNull(of(JSONObject()))
        assertNull(of(JSONObject().put("off_days", JSONArray(listOf("SUNDAY", 7)))))
        assertEquals(10, of(JSONObject().put("off_days", JSONArray(listOf("saturday", "SUNDAY"))))!!.total)
    }

    @Test fun amountFollowsThePublishedFormulaAndAddsUp() {
        // Published example: 18 of 20 days at Rp4.737.678.
        val estimate = AllowanceSimulationPolicy.estimate(AllowanceBasis(20, 18, 0, 0, listOf(AllowanceCut("Tidak hadir", 2))), 4_737_678)
        assertEquals(4_263_910, estimate.estimate)
        assertEquals(4_737_678, estimate.estimate + estimate.cuts.sumOf { it.second })
        for (total in 1..31) for (paid in 0..total) {
            val rest = total - paid
            val cuts = listOf(AllowanceCut("a", rest / 2), AllowanceCut("b", rest - rest / 2)).filter { it.days > 0 }
            val result = AllowanceSimulationPolicy.estimate(AllowanceBasis(total, paid, 0, 0, cuts), 3_701_709)
            assertEquals(3_701_709, result.estimate + result.cuts.sumOf { it.second })
        }
        val full = AllowanceSimulationPolicy.estimate(AllowanceBasis(22, 9, 2, 11, emptyList()), 3_701_709)
        assertEquals(3_701_709, full.estimate)
        assertEquals(3_701_709L * 9 / 22, full.settled)
    }

    @Test fun submittedClaimUsesTheMentorsCounts() {
        fun claim(vararg rows: Pair<String, String>) = AllowanceSimulationPolicy.basis(AllowanceClaimView.of(rows.map { AllowanceRow(it.first, it.second) }))
        val explained = claim("Total hari kerja" to "20", "Hari dibayar" to "18", "Tidak hadir" to "1", "Kehadiran belum tercatat" to "1")!!
        assertTrue(explained.submitted)
        assertEquals(listOf(AllowanceCut("Tidak hadir", 1), AllowanceCut("Belum tercatat", 1)), explained.cuts)
        assertEquals("Categories that do not explain the difference are not guessed", listOf(AllowanceCut("Hari tidak dibayar", 2)),
            claim("Total hari kerja" to "20", "Hari dibayar" to "18", "Tidak hadir" to "1")!!.cuts)
        assertNull(claim("Total hari kerja" to "0", "Hari dibayar" to "0"))
        assertNull(claim("Total hari kerja" to "20", "Hari dibayar" to "21"))
        assertNull(claim("Total hari kerja" to "20", "Hari dibayar" to "Belum dapat dipastikan"))
    }

    @Test fun typedAmountsAreCheckedAndFormatted() {
        assertEquals(3_701_709L, AllowanceSimulationPolicy.parse("3.701.709"))
        assertEquals(3_701_709L, AllowanceSimulationPolicy.parse("Rp 3701709"))
        for (bad in listOf("", "0", "3.701", "37017090", "-3701709", "3,7 juta", "3701709999999")) assertNull(bad, AllowanceSimulationPolicy.parse(bad))
        assertEquals("Rp3.701.709", AllowanceSimulationPolicy.rupiah(3_701_709))
    }

    @Test fun cityAmountNeedsMatchingCodeAndName() {
        assertEquals(3_701_709L, AllowanceCities.of("33.74", "Kota Semarang")?.amount)
        assertEquals(5_729_876L, AllowanceCities.of("3171", "Kota Administrasi Jakarta Pusat")?.amount)
        assertNull("The regency next to the city has its own amount", AllowanceCities.of("33.22", "Kabupaten Semarang"))
        assertNull("Another region list uses this code for a different city", AllowanceCities.of("1271", "Kota Sibolga"))
        assertNull(AllowanceCities.of(null, "Kota Semarang"))
        assertNull(AllowanceCities.of("33.74", null))
    }

    @Test fun taxIsOnlyCalledCoveredWhileTheRuleRuns() {
        assertTrue(AllowanceSimulationPolicy.taxCovered("2026-12-15"))
        assertFalse(AllowanceSimulationPolicy.taxCovered("2027-01-15"))
        assertFalse(AllowanceSimulationPolicy.taxCovered("bukan tanggal"))
    }
}

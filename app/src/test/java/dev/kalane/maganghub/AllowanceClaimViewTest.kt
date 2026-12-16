package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test

class AllowanceClaimViewTest {
    private val rows = listOf(
        AllowanceRow("Diajukan Mentor", "2030-02-27 09:05 WIB"),
        AllowanceRow("Total hari kerja", "4"), AllowanceRow("Hari dibayar", "3"), AllowanceRow("Hadir", "2"),
        AllowanceRow("Izin dibayar", "1"), AllowanceRow("Tidak hadir", "0"), AllowanceRow("Kehadiran ditolak", "0"),
        AllowanceRow("Kehadiran belum tercatat", "1"), AllowanceRow("Izin tidak dibayar", "0"), AllowanceRow("Hari tidak memenuhi syarat", "0"),
        AllowanceRow("Hari tidak dibayar", "1"), AllowanceRow("Persentase hari dibayar", "75%"),
        AllowanceRow("Rekening snapshot saat diajukan", "BANK SINTETIS\n•••• 5678\nPENERIMA SINTETIS"),
        AllowanceRow("Tanggal hadir", "2030-02-01\n2030-02-04"), AllowanceRow("Tanggal belum tercatat", "2030-02-05"),
        AllowanceRow("Tanggal tidak hadir", "Tidak ada"),
        AllowanceRow("Jadwal libur posisi", "2030-02-02\n2030-02-03"), AllowanceRow("Hari libur diterapkan", "2030-02-03: Libur sintetis"))

    @Test fun parsesCountsAndGroups() {
        assertTrue(AllowanceClaimView.isClaim(rows))
        val claim = AllowanceClaimView.of(rows)
        assertEquals("27 Februari 2030 pukul 09.05 WIB", claim.submitted)
        assertEquals(listOf(3L, 4L, 1L, 75L), listOf(claim.payable, claim.total, claim.unpaid, claim.percent))
        assertEquals(listOf("Kehadiran disetujui" to 2L, "Izin dibayar" to 1L), claim.paid)
        assertEquals(listOf("Belum tercatat" to 1L), claim.unpaidParts)
        assertEquals(2, claim.offDays) // 2030-02-03 counted once
        assertEquals(listOf("Kehadiran disetujui" to 2, "Tidak hadir" to 0, "Tanpa catatan kehadiran" to 1, "Jadwal libur posisi" to 2, "Hari libur" to 1),
            claim.categories.map { it.label to it.dates.size })
        assertEquals(AllowanceBank("BANK SINTETIS", "•••• 5678", "PENERIMA SINTETIS", null), claim.bank)
    }

    @Test fun uncertainValuesStayUnknown() {
        val claim = AllowanceClaimView.of(listOf(AllowanceRow("Hari dibayar", "Belum dapat dipastikan"), AllowanceRow("Persentase hari dibayar", "Belum dapat dipastikan"),
            AllowanceRow("Diajukan Mentor", "Waktu belum dapat dipastikan."), AllowanceRow("Rekening snapshot", "Belum tersedia")))
        assertNull(claim.payable); assertNull(claim.percent); assertNull(claim.submitted)
        assertEquals("Belum tersedia", claim.bank.fallback)
        assertFalse(AllowanceClaimView.isClaim(listOf(AllowanceRow("Jendela pengajuan", "x"))))
    }

    @Test fun bankWithoutNameKeepsMaskedNumber() =
        assertEquals(AllowanceBank(null, "•••• 1234", "NAMA", null), AllowanceClaimView.of(listOf(AllowanceRow("Rekening snapshot saat diajukan", "•••• 1234\nNAMA"))).bank)

    @Test fun formatsDates() {
        assertEquals("16 November 2026", AllowanceClaimView.date("2026-11-16"))
        assertEquals("bukan tanggal", AllowanceClaimView.date("bukan tanggal"))
    }
}

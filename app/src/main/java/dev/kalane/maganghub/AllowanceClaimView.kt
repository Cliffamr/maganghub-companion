package dev.kalane.maganghub

/** Read model for the submitted-claim layout, built only from AllowanceRepository rows (no amounts, no raw account). */
data class AllowanceCategory(val label: String, val dates: List<String>)
data class AllowanceBank(val bank: String?, val number: String?, val holder: String?, val fallback: String?)
data class AllowanceClaim(
    val submitted: String?, val payable: Long?, val total: Long?, val unpaid: Long?, val percent: Long?,
    val paid: List<Pair<String, Long?>>, val unpaidParts: List<Pair<String, Long>>,
    val categories: List<AllowanceCategory>, val offDays: Int, val bank: AllowanceBank
)

object AllowanceClaimView {
    private val months = listOf("Januari", "Februari", "Maret", "April", "Mei", "Juni", "Juli", "Agustus", "September", "Oktober", "November", "Desember")
    private val isoDate = Regex("(\\d{4})-(\\d{2})-(\\d{2})")

    fun isClaim(rows: List<AllowanceRow>): Boolean = rows.any { it.title == "Hari dibayar" }

    /** "2026-11-16" -> "16 November 2026"; anything else unchanged. */
    fun date(value: String): String = isoDate.matchEntire(value)?.destructured?.let { (y, m, d) ->
        months.getOrNull(m.toInt() - 1)?.let { "${d.toInt()} $it $y" }
    } ?: value

    /** "2026-12-16 13:55 WIB" -> "16 Desember 2026 pukul 13.55 WIB". */
    fun timestamp(value: String): String? = Regex("(\\d{4}-\\d{2}-\\d{2}) (\\d{2}):(\\d{2}) (WIB|WITA|WIT)").matchEntire(value)
        ?.destructured?.let { (d, h, m, zone) -> "${date(d)} pukul $h.$m $zone" }

    fun of(rows: List<AllowanceRow>): AllowanceClaim {
        val byTitle = rows.associate { it.title to it.detail }
        fun count(title: String): Long? = byTitle[title]?.trim()?.toLongOrNull()
        fun lines(title: String): List<String>? = byTitle[title]?.let { d -> if (d == "Tidak ada") emptyList() else d.lines().map { it.trim() }.filter { it.isNotEmpty() } }
        val categories = listOf(
            "Kehadiran disetujui" to "Tanggal hadir", "Izin dibayar" to "Tanggal izin dibayar", "Izin tidak dibayar" to "Tanggal izin tidak dibayar",
            "Tidak hadir" to "Tanggal tidak hadir", "Kehadiran ditolak" to "Tanggal kehadiran ditolak", "Tanpa catatan kehadiran" to "Tanggal belum tercatat",
            "Tidak memenuhi syarat" to "Tanggal tidak memenuhi syarat", "Jadwal libur posisi" to "Jadwal libur posisi", "Hari libur" to "Hari libur diterapkan"
        ).mapNotNull { (label, title) -> lines(title)?.let { AllowanceCategory(label, it) } }
        val offDays = (lines("Jadwal libur posisi").orEmpty() + lines("Hari libur diterapkan").orEmpty())
            .map { it.substringBefore(":").trim() }.toSet().size
        val unpaidParts = listOf("Tidak hadir" to "Tidak hadir", "Kehadiran ditolak" to "Kehadiran ditolak", "Belum tercatat" to "Kehadiran belum tercatat",
            "Izin tidak dibayar" to "Izin tidak dibayar", "Tidak memenuhi syarat" to "Hari tidak memenuhi syarat")
            .mapNotNull { (label, title) -> count(title)?.takeIf { it > 0 }?.let { label to it } }
        return AllowanceClaim(
            submitted = byTitle["Diajukan Mentor"]?.let { timestamp(it) },
            payable = count("Hari dibayar"), total = count("Total hari kerja"), unpaid = count("Hari tidak dibayar"),
            percent = byTitle["Persentase hari dibayar"]?.removeSuffix("%")?.toLongOrNull(),
            paid = listOf("Kehadiran disetujui" to count("Hadir"), "Izin dibayar" to count("Izin dibayar")),
            unpaidParts = unpaidParts, categories = categories, offDays = offDays, bank = bank(byTitle))
    }

    private fun bank(byTitle: Map<String, String>): AllowanceBank {
        val detail = byTitle["Rekening snapshot saat diajukan"]
            ?: return AllowanceBank(null, null, null, byTitle["Rekening snapshot"] ?: "Belum tersedia")
        val lines = detail.lines()
        val at = lines.indexOfFirst { it.startsWith("••••") || it == "Nomor belum tersedia" }
        if (at < 0) return AllowanceBank(null, null, null, detail)
        return AllowanceBank(lines.take(at).joinToString(" ").ifBlank { null }, lines[at], lines.drop(at + 1).joinToString(" ").ifBlank { null }, null)
    }
}

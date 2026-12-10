package dev.kalane.maganghub

data class ReportStatus(val key: String, val label: String, val marker: String, val color: Int)

/** Participant precedence and colors from first-party Dj-UBjbN.js; attendance approval is not log state. */
object AttendancePresentation {
    val approved = ReportStatus("approved", "Hadir disetujui", "check", 0xFF18A05E.toInt())
    val approvedLeave = ReportStatus("approvedLeave", "Izin disetujui", "minus", 0xFF18A05E.toInt())
    val absent = ReportStatus("absent", "Tidak Hadir", "circle", 0xFFD72638.toInt())
    val rejected = ReportStatus("rejected", "Kehadiran Ditolak", "cross", 0xFFD72638.toInt())
    val pending = ReportStatus("pending", "Menunggu Persetujuan", "diamond", 0xFF0759D8.toInt())
    val revision = ReportStatus("revision", "Uraian Aktivitas Perlu Diperbaiki", "triangle", 0xFFB85C00.toInt())
    val revisionSubmitted = ReportStatus("revisionSubmitted", "Perbaikan Uraian Aktivitas Menunggu Peninjauan", "diamond", 0xFF0759D8.toInt())
    val empty = ReportStatus("empty", "Belum Diisi", "ring", 0xFF7C889B.toInt())
    val holiday = ReportStatus("holiday", "Hari Libur", "square", 0xFF253858.toInt())

    fun status(status: String, approvalStatus: String, logState: String): ReportStatus = when {
        status == "DAYOFF" -> holiday
        status == "ABSENT" -> absent
        logState == "NEEDS_REVISION" -> revision
        approvalStatus == "REJECTED" -> rejected
        logState == "REVISION_SUBMITTED" -> revisionSubmitted
        logState == "COMPLETED" -> pending
        approvalStatus == "APPROVED" -> if (status == "ON_LEAVE") approvedLeave else approved
        approvalStatus == "SUBMITTED" -> pending
        else -> empty
    }
}

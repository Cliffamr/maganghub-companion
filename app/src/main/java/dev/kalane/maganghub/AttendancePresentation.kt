package dev.kalane.maganghub

data class ReportStatus(val key: String, val label: String, val marker: String, val color: Int)

/** Participant precedence and colors from first-party Dj-UBjbN.js; attendance approval is not log state. */
object AttendancePresentation {
    val approved get() = ReportStatus("approved", "Hadir disetujui", "check", NativeUi.color("#18A05E", "#72D9A1"))
    val approvedLeave get() = ReportStatus("approvedLeave", "Izin disetujui", "minus", NativeUi.color("#18A05E", "#72D9A1"))
    val absent get() = ReportStatus("absent", "Tidak Hadir", "circle", NativeUi.color("#D72638", "#FF9A91"))
    val rejected get() = ReportStatus("rejected", "Kehadiran Ditolak", "cross", NativeUi.color("#D72638", "#FF9A91"))
    val pending get() = ReportStatus("pending", "Menunggu Persetujuan", "diamond", NativeUi.color("#0759D8", "#80B4FF"))
    val revision get() = ReportStatus("revision", "Uraian Aktivitas Perlu Diperbaiki", "triangle", NativeUi.color("#B85C00", "#FFD18A"))
    val revisionSubmitted get() = ReportStatus("revisionSubmitted", "Perbaikan Uraian Aktivitas Menunggu Peninjauan", "diamond", NativeUi.color("#0759D8", "#80B4FF"))
    val empty get() = ReportStatus("empty", "Belum Diisi", "ring", NativeUi.color("#7C889B", "#B4C0D2"))
    val holiday get() = ReportStatus("holiday", "Hari Libur", "square", NativeUi.color("#253858", "#F1F5FB"))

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

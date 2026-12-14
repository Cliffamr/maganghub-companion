package dev.kalane.maganghub

import java.time.LocalDate

/** Picks an earlier official report as an editable starting point. Never sends, approves or schedules anything. */
object ReportCopyPolicy {
    /** Latest date before [before] whose official log exists and is not an unfinished draft. */
    fun latestEarlier(days: List<AttendanceDay>, before: String): String? {
        val limit = runCatching { LocalDate.parse(before) }.getOrNull() ?: return null
        return days.mapNotNull { day ->
            val date = runCatching { LocalDate.parse(day.date) }.getOrNull() ?: return@mapNotNull null
            val state = day.logState.trim().uppercase()
            if (date < limit && state.isNotEmpty() && state != "DRAFT" && day.status != "DAYOFF" && day.status != "ABSENT") date else null
        }.maxOrNull()?.toString()
    }
}

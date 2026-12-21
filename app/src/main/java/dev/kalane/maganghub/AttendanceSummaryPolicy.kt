package dev.kalane.maganghub

import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/** Counts per official status for one period; derived only from verified history, never estimated. */
data class AttendanceSummary(
    val start: String,
    val end: String,
    val approved: Int,
    val approvedLeave: Int,
    val absent: Int,
    val waiting: Int,
    val needsRevision: Int,
    val rejected: Int,
    val notFilled: Int,
    val dayOff: Int,
    /** Approved work days in a row up to today, within this period; holidays and an unfilled today do not break it. */
    val streak: Int = 0
) {
    val counted: Int get() = approved + approvedLeave + absent + waiting + needsRevision + rejected + notFilled + dayOff
}

object AttendanceSummaryPolicy {
    /** Days after [today] are not counted: the future is neither absent nor missing. */
    fun summarize(
        start: LocalDate, end: LocalDate, today: LocalDate, days: List<AttendanceDay>,
        holidays: Set<String>, offDayNames: Set<String>
    ): AttendanceSummary {
        val byDate = days.associateBy { it.date }
        var approved = 0; var leave = 0; var absent = 0; var waiting = 0
        var revision = 0; var rejected = 0; var empty = 0; var off = 0; var streak = 0
        var date = start
        val last = if (today < end) today else end
        while (date <= last) {
            val status = if (date.dayOfWeek.name in offDayNames || date.toString() in holidays) AttendancePresentation.holiday
            else byDate[date.toString()].let { AttendancePresentation.status(it?.status.orEmpty(), it?.approvalStatus.orEmpty(), it?.logState.orEmpty()) }
            when (status.key) {
                "approved", "approvedLeave", "holiday" -> {}
                else -> if (date != today) streak = 0 // today may still be filled in
            }
            if (status.key == "approved" || status.key == "approvedLeave") streak++
            when (status.key) {
                "approved" -> approved++
                "approvedLeave" -> leave++
                "absent" -> absent++
                "pending", "revisionSubmitted" -> waiting++
                "revision" -> revision++
                "rejected" -> rejected++
                "holiday" -> off++
                else -> empty++
            }
            date = date.plusDays(1)
        }
        return AttendanceSummary(start.toString(), end.toString(), approved, leave, absent, waiting, revision, rejected, empty, off, streak)
    }

    /** Null when the snapshot does not describe a coherent period; callers then show no numbers. */
    fun fromSnapshot(snapshot: AttendanceHistorySnapshot): AttendanceSummary? {
        val period = snapshot.periods.getOrNull(snapshot.periodIndex) ?: return null
        val start = runCatching { LocalDate.parse(period.start) }.getOrNull() ?: return null
        val end = runCatching { LocalDate.parse(period.end) }.getOrNull() ?: return null
        val today = runCatching { LocalDate.parse(snapshot.today) }.getOrNull() ?: return null
        if (end < start || today < start) return null
        val offDays: JSONObject? = snapshot.profile
        val array = offDays?.optJSONArray("off_days")
        val names = if (array == null) emptySet() else (0 until array.length())
            .mapNotNull { array.opt(it) as? String }.map { it.trim().uppercase(Locale.ROOT) }.toSet()
        return summarize(start, end, today, snapshot.days, snapshot.holidays, names)
    }
}

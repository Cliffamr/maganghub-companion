package dev.kalane.maganghub

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A report the user wrote for one date only. Saving it for a later date is the user's approval to send exactly this text on
 * that date at that time; a report for the current date is only sent after a separate review and approval.
 */
data class DatedReport(
    val id: String, val date: String, val activity: String, val lesson: String, val obstacles: String,
    /** This report's own send time; null follows the default "Jam kirim" setting. */
    val sendMinute: Int? = null,
    /** Name of the template the text was copied from; a label only, later template edits do not change this report. */
    val source: String = "",
    /** Account that approved sending this text at [sendMinute] on [date]. Empty means not approved; one attempt uses it up. */
    val approvedBy: String = "",
    val leaveReason: String? = null
) {
    val approved: Boolean get() = approvedBy.isNotEmpty()
}

/** What a schedule is doing, with its short label and colour tone. */
internal enum class DatedState(val label: String, val tone: String) {
    PENDING("Perlu disetujui", "warning"),
    APPROVED("Disetujui", "success"),
    SENDING("Sedang dikirim", "info"),
    SENT("Terkirim", "success"),
    UNCERTAIN("Perlu dicek di riwayat", "warning"),
    SKIPPED("Dilewati", "neutral"),
    TOO_LATE("Jam kirim sudah lewat", "danger"),
    MISSED("Sudah lewat", "neutral"),
    LATER("Dijadwalkan", "info"),
    UNKNOWN("Menunggu waktu server", "neutral")
}

/** What the user is told once on the day itself: approve it, it will be sent, or it cannot be sent yet. */
internal enum class DayNotice { APPROVE, SCHEDULED, BLOCKED }

/** Server-date rules for prepared reports. An unknown server date always means "not yet", never the phone's date. */
internal object DatedReportPolicy {
    const val MAX_REPORTS = 31
    const val MAX_DAYS_AHEAD = 60L
    private const val MAX_SOURCE = 80
    private const val REMIND_BEFORE = 6 * 60
    private const val MORNING = 7 * 60
    private const val WAKE_BEFORE = 60
    /** A send from just before midnight may still be reporting back. */
    private const val MIDNIGHT_GRACE = 10
    private val labelFormat = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", Locale.forLanguageTag("id-ID"))

    fun valid(report: DatedReport): Boolean = AutoSubmitPolicy.validUuid(report.id) && AutoSubmitPolicy.validDate(report.date) &&
        AutoSubmitPolicy.validReportFields(report.activity, report.lesson, report.obstacles, report.leaveReason) &&
        (report.sendMinute == null || AutoSubmitPolicy.validSendMinute(report.sendMinute)) && report.source.length <= MAX_SOURCE &&
        // An approval names its account and its time, so a later change of the default time never moves it.
        (!report.approved || AutoSubmitPolicy.validUuid(report.approvedBy) && report.sendMinute != null)

    fun selectable(date: String, today: String): Boolean {
        val chosen = parse(date) ?: return false
        val server = parse(today) ?: return false
        return !chosen.isBefore(server) && !chosen.isAfter(server.plusDays(MAX_DAYS_AHEAD))
    }

    fun label(date: String): String = parse(date)?.format(labelFormat).orEmpty()

    private fun own(report: DatedReport, plan: ScheduledReport?) = plan?.takeIf { it.templateId == report.id && it.date == report.date }

    /** The time this report is sent: the approved time once approved, else its own time, else [defaultMinute]. */
    fun sendMinute(report: DatedReport, plan: ScheduledReport?, defaultMinute: Int): Int =
        own(report, plan)?.takeIf { it.state in setOf("ARMED", "CLAIMED") }?.sendMinute ?: report.sendMinute ?: defaultMinute

    /** The state an approval itself gives; null when the report's date decides instead. */
    fun planState(state: String?): DatedState? = when (state) {
        "ARMED" -> DatedState.APPROVED
        "CLAIMED" -> DatedState.SENDING
        "SENT" -> DatedState.SENT
        "UNCERTAIN" -> DatedState.UNCERTAIN
        "SKIPPED" -> DatedState.SKIPPED
        else -> null
    }

    /** [minuteNow] is the server minute of the day, or null when only the date matters. */
    fun state(report: DatedReport, today: String, plan: ScheduledReport?, defaultMinute: Int, minuteNow: Int? = null): DatedState {
        planState(own(report, plan)?.state)?.let { return it }
        val chosen = parse(report.date)
        val server = parse(today)
        return when {
            chosen == null || server == null -> DatedState.UNKNOWN
            chosen.isBefore(server) -> DatedState.MISSED
            chosen.isAfter(server) -> if (report.approved) DatedState.LATER else DatedState.PENDING
            minuteNow != null && minuteNow >= sendMinute(report, plan, defaultMinute) -> DatedState.TOO_LATE
            else -> if (report.approved) DatedState.APPROVED else DatedState.PENDING
        }
    }

    /** Six hours before sending, when the day's work is mostly done; early sends get at least one hour. */
    fun remindFrom(sendMinute: Int): Int = maxOf(minOf(MORNING, sendMinute - 60).coerceAtLeast(0), sendMinute - REMIND_BEFORE)

    /** True while today's prepared report can still be approved and has no result of its own. */
    fun awaitingApproval(reports: List<DatedReport>, plan: ScheduledReport?, clock: JSONObject?, defaultMinute: Int): Boolean {
        val today = clock?.optString("today").orEmpty()
        val minute = minuteOf(clock) ?: return false
        val report = reports.firstOrNull { it.date == today } ?: return false
        return !report.approved && minute < sendMinute(report, plan, defaultMinute) &&
            !(plan != null && plan.date == today && plan.state !in setOf("CANCELLED", "FAILED"))
    }

    /** At most one notice per date, from [remindFrom] until the send time. [canSend] is whether Android allows the send. */
    fun notice(reports: List<DatedReport>, plan: ScheduledReport?, clock: JSONObject?, defaultMinute: Int, lastNoticed: String, canSend: Boolean): DayNotice? {
        val report = reports.firstOrNull { it.date == clock?.optString("today") } ?: return null
        val minute = minuteOf(clock) ?: return null
        val send = sendMinute(report, plan, defaultMinute)
        if (report.date == lastNoticed || minute < remindFrom(send) || minute >= send) return null
        return when {
            awaitingApproval(reports, plan, clock, defaultMinute) -> DayNotice.APPROVE
            own(report, plan)?.state != "ARMED" && !(report.approved && canArm(plan, report.date, minute)) -> null
            report.leaveReason != null || canSend -> DayNotice.SCHEDULED
            else -> DayNotice.BLOCKED
        }
    }

    /** Today's report when it was approved beforehand and nothing has been sent or is being sent for this date. */
    fun armable(reports: List<DatedReport>, plan: ScheduledReport?, clock: JSONObject?): DatedReport? {
        val report = reports.firstOrNull { it.date == clock?.optString("today") && it.approved } ?: return null
        AutoSubmitPolicy.startDelay(clock, report.date, report.sendMinute ?: return null) ?: return null
        return report.takeIf { canArm(plan, report.date, minuteOf(clock) ?: return null) }
    }

    private fun canArm(plan: ScheduledReport?, today: String, minute: Int): Boolean = when {
        plan == null -> true
        plan.date == today -> plan.state in setOf("CANCELLED", "FAILED", "SKIPPED")
        plan.date > today -> false
        else -> plan.state != "CLAIMED" || minute >= MIDNIGHT_GRACE
    }

    /** Time until the app should wake for the next approved report: an hour before its send, but not before its own date. */
    fun wakeDelay(reports: List<DatedReport>, clock: JSONObject?): Long? = try {
        clock?.let {
            val now = it.getLong("epoch_ms")
            val zone = ZoneId.of(it.getString("timezone"))
            reports.filter { report -> report.approved && report.sendMinute != null && parse(report.date) != null }.map { report ->
                val minute = maxOf(0, report.sendMinute!! - WAKE_BEFORE)
                LocalDate.parse(report.date).atTime(minute / 60, minute % 60).atZone(zone).toInstant().toEpochMilli() - now
            }.filter { delay -> delay > 0 }.minOrNull()
        }
    } catch (_: Exception) { null }

    /** A send in progress blocks everything; an approval or uncertain result blocks only its own date, as [AutoSubmitStore.arm] does. */
    fun blocksNewPlan(plan: ScheduledReport?, today: String): Boolean = when (plan?.state) {
        null, "CANCELLED", "FAILED", "SKIPPED", "SENT" -> false
        "ARMED", "UNCERTAIN" -> parse(today) == null || plan.date >= today
        else -> true
    }

    fun minuteOf(clock: JSONObject?): Int? = try {
        clock?.let { Instant.ofEpochMilli(it.getLong("epoch_ms")).atZone(ZoneId.of(it.getString("timezone"))) }
            ?.let { it.hour * 60 + it.minute }
    } catch (_: Exception) { null }

    private fun parse(value: String): LocalDate? = if (AutoSubmitPolicy.validDate(value)) LocalDate.parse(value) else null
}

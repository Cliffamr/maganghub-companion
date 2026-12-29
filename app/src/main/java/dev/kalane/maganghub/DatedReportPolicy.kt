package dev.kalane.maganghub

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A report the user wrote for one date only. It is text, never an authorization: nothing is sent until the user reviews
 * and approves it on that same server date.
 */
data class DatedReport(
    val id: String, val date: String, val activity: String, val lesson: String, val obstacles: String,
    /** This report's own send time; null follows the default "Jam kirim" setting. */
    val sendMinute: Int? = null,
    /** Name of the template the text was copied from; a label only, later template edits do not change this report. */
    val source: String = ""
)

/** Server-date rules for prepared reports. An unknown server date always means "not yet", never the phone's date. */
internal object DatedReportPolicy {
    const val MAX_REPORTS = 31
    const val MAX_DAYS_AHEAD = 60L
    const val NEEDS_APPROVAL = "ketuk untuk menyetujui"
    private const val MAX_SOURCE = 80
    private const val REMIND_BEFORE = 6 * 60
    private const val MORNING = 7 * 60
    private val labelFormat = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", Locale.forLanguageTag("id-ID"))

    fun valid(report: DatedReport): Boolean = AutoSubmitPolicy.validUuid(report.id) && AutoSubmitPolicy.validDate(report.date) &&
        AutoSubmitPolicy.templateErrors("valid", report.activity, report.lesson, report.obstacles).isEmpty() &&
        (report.sendMinute == null || AutoSubmitPolicy.validSendMinute(report.sendMinute)) && report.source.length <= MAX_SOURCE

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

    /** Words for an approval's own state; null when the report's date decides instead. */
    fun planStatus(state: String?): String? = when (state) {
        "ARMED" -> "sudah disetujui, dikirim otomatis"
        "CLAIMED" -> "sedang dikirim"
        "SENT" -> "sudah terkirim"
        "UNCERTAIN" -> "hasil belum pasti, periksa riwayat"
        "SKIPPED" -> "dilewati, sudah ada catatan"
        else -> null
    }

    /** [minuteNow] is the server minute of the day, or null when only the date matters. */
    fun status(report: DatedReport, today: String, plan: ScheduledReport?, defaultMinute: Int, minuteNow: Int? = null): String {
        planStatus(own(report, plan)?.state)?.let { return it }
        val chosen = parse(report.date)
        val server = parse(today)
        return when {
            chosen == null || server == null -> "menunggu waktu server"
            chosen.isBefore(server) -> "sudah lewat, tidak terkirim"
            chosen.isAfter(server) -> "diingatkan pada harinya"
            minuteNow != null && minuteNow >= sendMinute(report, plan, defaultMinute) -> "jam kirim sudah lewat"
            else -> NEEDS_APPROVAL
        }
    }

    /** Six hours before sending, when the day's work is mostly done; early sends get at least one hour. */
    fun remindFrom(sendMinute: Int): Int = maxOf(minOf(MORNING, sendMinute - 60).coerceAtLeast(0), sendMinute - REMIND_BEFORE)

    /** True while today's prepared report can still be approved and has no result of its own. */
    fun awaitingApproval(reports: List<DatedReport>, plan: ScheduledReport?, clock: JSONObject?, defaultMinute: Int): Boolean {
        val today = clock?.optString("today").orEmpty()
        val minute = minuteOf(clock) ?: return false
        val report = reports.firstOrNull { it.date == today } ?: return false
        return minute < sendMinute(report, plan, defaultMinute) &&
            !(plan != null && plan.date == today && plan.state !in setOf("CANCELLED", "FAILED"))
    }

    fun remindNow(reports: List<DatedReport>, plan: ScheduledReport?, clock: JSONObject?, defaultMinute: Int, lastReminded: String): Boolean {
        val report = reports.firstOrNull { it.date == clock?.optString("today") } ?: return false
        return awaitingApproval(reports, plan, clock, defaultMinute) && report.date != lastReminded &&
            (minuteOf(clock) ?: -1) >= remindFrom(sendMinute(report, plan, defaultMinute))
    }

    /** A send in progress blocks everything; an uncertain result blocks only its own date, as [AutoSubmitStore.arm] does. */
    fun blocksNewPlan(plan: ScheduledReport?, today: String): Boolean = when (plan?.state) {
        null, "CANCELLED", "FAILED", "SKIPPED", "SENT" -> false
        "UNCERTAIN" -> parse(today) == null || plan.date == today
        else -> true
    }

    fun minuteOf(clock: JSONObject?): Int? = try {
        clock?.let { Instant.ofEpochMilli(it.getLong("epoch_ms")).atZone(ZoneId.of(it.getString("timezone"))) }
            ?.let { it.hour * 60 + it.minute }
    } catch (_: Exception) { null }

    private fun parse(value: String): LocalDate? = if (AutoSubmitPolicy.validDate(value)) LocalDate.parse(value) else null
}

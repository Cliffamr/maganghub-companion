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
data class DatedReport(val id: String, val date: String, val activity: String, val lesson: String, val obstacles: String)

/** Server-date rules for prepared reports. An unknown server date always means "not yet", never the phone's date. */
internal object DatedReportPolicy {
    const val MAX_REPORTS = 31
    const val MAX_DAYS_AHEAD = 60L
    private const val REMIND_BEFORE = 6 * 60
    private const val MORNING = 7 * 60
    private val labelFormat = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", Locale.forLanguageTag("id-ID"))

    fun valid(report: DatedReport): Boolean = AutoSubmitPolicy.validUuid(report.id) && AutoSubmitPolicy.validDate(report.date) &&
        AutoSubmitPolicy.templateErrors("valid", report.activity, report.lesson, report.obstacles).isEmpty()

    fun selectable(date: String, today: String): Boolean {
        val chosen = parse(date) ?: return false
        val server = parse(today) ?: return false
        return !chosen.isBefore(server) && !chosen.isAfter(server.plusDays(MAX_DAYS_AHEAD))
    }

    fun label(date: String): String = parse(date)?.format(labelFormat).orEmpty()

    /** [minuteNow] is the server minute of the day, or null when only the date matters. */
    fun status(report: DatedReport, today: String, plan: ScheduledReport?, sendMinute: Int, minuteNow: Int? = null): String {
        val own = plan?.takeIf { it.templateId == report.id && it.date == report.date }
        when (own?.state) {
            "ARMED" -> return "terjadwal ${AutoSubmitPolicy.timeLabel(own.sendMinute)}"
            "CLAIMED" -> return "sedang dikirim"
            "SENT" -> return "terkirim"
            "UNCERTAIN" -> return "hasil belum pasti, periksa riwayat"
            "SKIPPED" -> return "dilewati, sudah ada catatan"
        }
        val chosen = parse(report.date)
        val server = parse(today)
        return when {
            chosen == null || server == null -> "menunggu waktu server"
            chosen.isBefore(server) -> "sudah lewat, tidak terkirim"
            chosen.isAfter(server) -> "disetujui pada harinya"
            minuteNow != null && minuteNow >= sendMinute -> "jam kirim sudah lewat"
            else -> "perlu disetujui hari ini"
        }
    }

    /** Six hours before sending, when the day's work is mostly done; early sends get at least one hour. */
    fun remindFrom(sendMinute: Int): Int = maxOf(minOf(MORNING, sendMinute - 60).coerceAtLeast(0), sendMinute - REMIND_BEFORE)

    /** True while today's prepared report can still be approved and has no result of its own. */
    fun awaitingApproval(reports: List<DatedReport>, plan: ScheduledReport?, clock: JSONObject?, sendMinute: Int): Boolean {
        val today = clock?.optString("today").orEmpty()
        val minute = minuteOf(clock) ?: return false
        return reports.any { it.date == today } && minute < sendMinute &&
            !(plan != null && plan.date == today && plan.state !in setOf("CANCELLED", "FAILED"))
    }

    fun remindNow(reports: List<DatedReport>, plan: ScheduledReport?, clock: JSONObject?, sendMinute: Int, lastReminded: String): Boolean =
        awaitingApproval(reports, plan, clock, sendMinute) && clock?.optString("today") != lastReminded &&
            (minuteOf(clock) ?: -1) >= remindFrom(sendMinute)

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

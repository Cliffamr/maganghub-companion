package dev.kalane.maganghub

import org.json.JSONObject
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId


data class ReportTemplate(
    val id: String,
    val name: String,
    val activity: String,
    val lesson: String,
    val obstacles: String,
    /** ISO weekdays 1 (Monday) to 7 (Sunday). Empty means every day. A label only; never authorizes a send. */
    val weekdays: Set<Int>
) {
    /** Keeps the original five-field constructor (tests and 0.7.x callers construct templates without weekdays). */
    constructor(id: String, name: String, activity: String, lesson: String, obstacles: String) :
        this(id, name, activity, lesson, obstacles, emptySet())
}

data class ScheduledReport(
    val id: String,
    val date: String,
    val ownerId: String,
    val sessionVersion: Long,
    val templateId: String,
    val activity: String,
    val lesson: String,
    val obstacles: String,
    val state: String,
    val message: String
)

/** Server-clock-only rules for the one explicitly authorized dated report. */
object AutoSubmitPolicy {
    private const val MIN_TEXT = 100
    private const val MAX_TEXT = 5_000
    private const val MAX_NAME = 80
    private const val OPEN_MINUTE = 23 * 60
    private const val CLOSE_MINUTE = OPEN_MINUTE + 9
    private val uuid = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89a-bA-B][0-9a-fA-F]{3}-[0-9a-fA-F]{12}")
    private val datePattern = Regex("\\d{4}-\\d{2}-\\d{2}")

    private val weekdayNames = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")

    fun weekdayCodes(days: Set<Int>): String = days.sorted().joinToString(",")

    /** Strict "1,3,5" form; null when malformed, duplicated or out of range. */
    fun parseWeekdays(value: String): Set<Int>? {
        if (value.isEmpty()) return emptySet()
        if (value.length > 13) return null
        val numbers = value.split(',').map { it.toIntOrNull() ?: return null }
        if (numbers.any { it !in 1..7 } || numbers.toSet().size != numbers.size) return null
        return numbers.toSet()
    }

    fun weekdayLabel(days: Set<Int>): String =
        if (days.isEmpty()) "Setiap hari" else days.sorted().filter { it in 1..7 }.joinToString(", ") { weekdayNames[it - 1] }

    fun appliesOn(template: ReportTemplate, date: LocalDate): Boolean =
        template.weekdays.isEmpty() || date.dayOfWeek.value in template.weekdays

    fun templateErrors(name: String, activity: String, lesson: String, obstacles: String): List<String> {
        val errors = ArrayList<String>(4)
        if (!within(name, 1, MAX_NAME)) errors += "Nama template harus 1-80 karakter."
        if (!within(activity, MIN_TEXT, MAX_TEXT)) errors += "Uraian aktivitas harus 100-5000 karakter."
        if (!within(lesson, MIN_TEXT, MAX_TEXT)) errors += "Pembelajaran harus 100-5000 karakter."
        if (!within(obstacles, MIN_TEXT, MAX_TEXT)) errors += "Kendala harus 100-5000 karakter."
        return errors
    }

    fun delay(clock: JSONObject?, date: String): Long? {
        val trusted = trustedClock(clock) ?: return null
        if (trusted.date.toString() != date || trusted.time >= LocalTime.of(23, 0)) return null
        val target = trusted.date.atTime(23, 0).atZone(trusted.zone).toInstant().toEpochMilli()
        return (target - trusted.epoch).takeIf { it >= 0L }
    }

    fun permits(
        report: ScheduledReport,
        snapshot: AttendanceSnapshot,
        clock: JSONObject?,
        currentVersion: Long
    ): Boolean {
        if (report.state != "ARMED" && report.state != "CLAIMED") return false
        if (!validUuid(report.id) || !validUuid(report.ownerId) || !validUuid(report.templateId)) return false
        if (parseDate(report.date) == null ||
            !validText(report.activity) || !validText(report.lesson) || !validText(report.obstacles)
        ) return false
        if (currentVersion < 0L || report.sessionVersion != currentVersion || snapshot.sessionVersion != currentVersion) return false
        if (!snapshot.editable || snapshot.surveyBlocked || snapshot.attendance != null || snapshot.log != null) return false
        if (snapshot.date != report.date || parseDate(snapshot.date) == null) return false
        val owner = exactString(snapshot.profile, "id") ?: return false
        if (owner != report.ownerId) return false

        val home = snapshot.home ?: return false
        val homeDate = exactString(home, "date") ?: return false
        if (homeDate != report.date ||
            exactBoolean(home, "has_attendance") != false ||
            exactBoolean(home, "is_holiday") != false ||
            exactBoolean(home, "is_scheduled_off_day") != false
        ) return false

        val trusted = trustedClock(clock) ?: return false
        if (trusted.date.toString() != report.date) return false
        val minute = trusted.time.hour * 60 + trusted.time.minute
        return minute in OPEN_MINUTE..CLOSE_MINUTE
    }

    internal fun validUuid(value: String): Boolean = uuid.matches(value)

    internal fun validDate(value: String): Boolean = parseDate(value) != null

    private fun validText(value: String): Boolean = within(value, MIN_TEXT, MAX_TEXT)

    private fun within(value: String, min: Int, max: Int): Boolean {
        val length = value.trim().length
        return length in min..max
    }

    private fun parseDate(value: String): LocalDate? {
        if (!datePattern.matches(value)) return null
        return try { LocalDate.parse(value) } catch (_: DateTimeException) { null }
    }

    private fun exactString(value: JSONObject, key: String): String? =
        if (value.has(key) && value.opt(key) is String) value.optString(key) else null

    private fun exactBoolean(value: JSONObject, key: String): Boolean? =
        if (value.has(key) && value.opt(key) is Boolean) value.optBoolean(key) else null

    private data class TrustedClock(val epoch: Long, val zone: ZoneId, val date: LocalDate, val time: LocalTime)

    private fun trustedClock(clock: JSONObject?): TrustedClock? {
        if (clock == null) return null
        return try {
            val rawEpoch = clock.opt("epoch_ms")
            val epoch = when (rawEpoch) {
                is Long -> rawEpoch
                is Int -> rawEpoch.toLong()
                else -> return null
            }
            if (epoch < 0L) return null
            val zoneName = exactString(clock, "timezone") ?: return null
            val declaredDate = exactString(clock, "today") ?: return null
            val declared = parseDate(declaredDate) ?: return null
            val zone = ZoneId.of(zoneName)
            val local = Instant.ofEpochMilli(epoch).atZone(zone)
            if (local.toLocalDate() != declared) return null
            TrustedClock(epoch, zone, declared, local.toLocalTime())
        } catch (_: DateTimeException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }
}
package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

data class ParticipantWarning(val id: String, val rule: String, val start: String, val end: String, val absentDays: Int)
data class ParticipantHome(val accountId: String, val date: String, val underSupervision: Boolean,
    val warningsKnown: Boolean, val warnings: List<ParticipantWarning>, val sessionVersion: Long,
    val hasAttendance: Boolean? = null, val offDay: Boolean? = null, val holidayName: String = "",
    val surveyBlocked: Boolean? = null, val revisionCount: Int? = null, val oldestRevision: String? = null,
    val pendingCount: Int? = null,
    /** Only today's status is read so far; warnings and counts are still on their way, not failed. */
    val detailsPending: Boolean = false) {
    /** Keeps the warnings and counts of the previous load in view until this load has read them again. */
    internal fun withDetailsOf(previous: ParticipantHome?): ParticipantHome =
        if (previous == null || previous.detailsPending || previous.sessionVersion != sessionVersion ||
            previous.accountId != accountId || previous.date != date) this
        else copy(warningsKnown = previous.warningsKnown, warnings = previous.warnings, revisionCount = previous.revisionCount,
            oldestRevision = previous.oldestRevision, pendingCount = previous.pendingCount, detailsPending = false)
}

/** Reads that do not depend on each other start together. A result only counts once the caller has verified the own profile. */
internal class HomeReads(api: ParticipantApi, withClock: Boolean) {
    internal class Clock(val body: String, val started: Long, val received: Long)
    private val pool = Executors.newFixedThreadPool(3)
    private val home = pool.submit(Callable { api.read("/users/me/home") })
    private val surveys = pool.submit(Callable { api.list("/surveys") })
    private val clock = if (!withClock) null else pool.submit(Callable {
        val started = android.os.SystemClock.elapsedRealtime()
        val body = api.read("/system/time").toString()
        Clock(body, started, android.os.SystemClock.elapsedRealtime())
    })
    init { pool.shutdown() }

    fun home(): JSONObject = await(home)
    fun surveys(): List<JSONObject> = await(surveys)
    fun clock(): Clock? = clock?.let { await(it) }
    private fun <T> await(result: Future<T>): T = try { result.get() } catch (error: ExecutionException) { throw error.cause ?: error }
}

class ParticipantHomeRepository internal constructor(private val transport: AttendanceTransport) {
    fun load(): ParticipantHome {
        val api = ParticipantApi(null, transport)
        return details(api, today(api, HomeReads(api, false)))
    }

    /** Everything the "Hari Ini" card needs, and nothing it does not. */
    internal fun today(api: ParticipantApi, reads: HomeReads): ParticipantHome {
        val profile = api.profile
        val home = reads.home().opt("data") as? JSONObject ?: api.invalid()
        val date = api.string(home, "date")
        if (!date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) || runCatching { LocalDate.parse(date) }.isFailure) api.invalid()
        for (field in listOf("has_attendance", "is_scheduled_off_day", "is_holiday")) if (home.opt(field) !is Boolean) api.invalid()
        val supervision = profile.optJSONObject("supervision")?.opt("under_supervision")
        if (supervision != null && supervision != JSONObject.NULL && supervision !is Boolean) api.invalid()
        val surveyBlocked = try {
            reads.surveys().map { row ->
                val type = api.string(row, "type")
                val blocked = row.opt("blocks_attendance") as? Boolean ?: api.invalid()
                blocked && type == "PARTICIPANT_END_OF_PROGRAM"
            }.any { it }
        } catch (_: Exception) { null }
        api.guard()
        return ParticipantHome(api.participantId, date, supervision == true, false, emptyList(), api.sessionVersion,
            home.getBoolean("has_attendance"), home.getBoolean("is_holiday") || home.getBoolean("is_scheduled_off_day"),
            home.optJSONObject("holiday")?.opt("name") as? String ?: "", surveyBlocked, detailsPending = true)
    }

    /** Warnings and the activity summary: one read per internship month, so they never hold back today's status. */
    internal fun details(api: ParticipantApi, today: ParticipantHome): ParticipantHome {
        val profile = api.profile
        val date = today.date
        var known = true
        val warnings = try {
            val response = api.read("/participant-absence-warnings/me")
            val data = response.opt("data") as? JSONArray ?: api.invalid()
            if (data.length() > 1_000) api.invalid()
            for (meta in listOfNotNull(response, response.optJSONObject("pagination"), response.optJSONObject("meta"))) {
                for (key in listOf("total", "page", "last_page", "total_pages", "next_page")) {
                    if (!meta.has(key) || (key == "next_page" && meta.isNull(key))) continue
                    val number = (meta.opt(key) as? Number)?.toString()?.toLongOrNull() ?: api.invalid()
                    if (number < 0 || (key == "total" && number != data.length().toLong()) ||
                        (key in listOf("page", "last_page", "total_pages") && number > 1) ||
                        (key == "next_page" && number != 0L)) api.invalid()
                }
                for (key in listOf("has_more", "hasNext")) if (meta.has(key) && meta.opt(key) != false) api.invalid()
            }
            for (key in listOf("pagination", "meta")) if (response.has(key) && response.opt(key) !is JSONObject) api.invalid()
            val rows = (0 until data.length()).map { index ->
                val row = data.opt(index) as? JSONObject ?: api.invalid()
                val start = api.string(row, "period_start")
                val end = api.string(row, "period_end")
                if (AttendanceHistoryPolicy.profileDate(start)?.toString() != start ||
                    AttendanceHistoryPolicy.profileDate(end)?.toString() != end || end < start) api.invalid()
                val days = (row.opt("absent_days") as? Number)?.toString()?.toIntOrNull()?.takeIf { it >= 0 } ?: api.invalid()
                ParticipantWarning(api.string(row, "id"), api.string(row, "rule"), start, end, days)
            }
            listOf("CONSECUTIVE_ABSENCE", "MONTHLY_ABSENCE").mapNotNull { rule ->
                rows.firstOrNull { it.rule == rule && date >= it.start && date <= it.end }
            }
        } catch (_: Exception) { known = false; emptyList() }
        var revisionCount: Int? = null
        var oldestRevision: String? = null
        var pendingCount: Int? = null
        try {
            val start = AttendanceHistoryPolicy.profileDate(api.string(profile, "internship_start_date")) ?: api.invalid()
            val end = AttendanceHistoryPolicy.profileDate(api.string(profile, "internship_end_date")) ?: api.invalid()
            if (end < start || end > start.plusMonths(24).minusDays(1)) api.invalid()
            val until = minOf(LocalDate.parse(date), end)
            fun ownRows(rows: List<JSONObject>, month: LocalDate? = null): Map<String, JSONObject> {
                val result = linkedMapOf<String, JSONObject>()
                for (row in rows) {
                    if (api.identifier(row.opt("participant_id")) != api.participantId) api.invalid()
                    val raw = api.string(row, "date")
                    val day = AttendanceHistoryPolicy.profileDate(raw) ?: api.invalid()
                    if (raw != day.toString() || day < start || day > until ||
                        (month != null && day.withDayOfMonth(1) != month) || result.put(raw, row) != null) api.invalid()
                }
                return result
            }
            val attendances = if (until < start) emptyMap() else ownRows(api.list("/attendances", mapOf(
                "participant_id" to api.participantId, "start_date" to start.toString(), "end_date" to until.toString())))
            val logs = linkedMapOf<String, JSONObject>()
            var month = start.withDayOfMonth(1)
            while (month <= until) {
                logs.putAll(ownRows(api.list("/daily-logs", mapOf("participant_id" to api.participantId,
                    "date" to month.toString())), month))
                month = month.plusMonths(1)
            }
            val revisions = logs.filterValues { api.string(it, "state") == "NEEDS_REVISION" }.keys
            val pending = attendances.filter { (day, row) ->
                val approval = api.string(row, "approval_status")
                val status = api.string(row, "status")
                approval == "SUBMITTED" && status !in setOf("ABSENT", "DAYOFF") && day !in revisions
            }
            revisionCount = revisions.size
            oldestRevision = revisions.minOrNull()
            pendingCount = pending.size
        } catch (_: Exception) { /* Unknown is not an empty activity summary. */ }
        api.guard()
        return today.copy(warningsKnown = known, warnings = warnings, revisionCount = revisionCount,
            oldestRevision = oldestRevision, pendingCount = pendingCount, detailsPending = false)
    }
}

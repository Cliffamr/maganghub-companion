package dev.kalane.maganghub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class ParticipantWarning(val id: String, val rule: String, val start: String, val end: String, val absentDays: Int)
data class ParticipantHome(val accountId: String, val date: String, val underSupervision: Boolean,
    val warningsKnown: Boolean, val warnings: List<ParticipantWarning>, val sessionVersion: Long)

class ParticipantHomeRepository private constructor(private val context: Context?, private val transport: AttendanceTransport) {
    constructor(context: Context) : this(context.applicationContext, HttpsAttendanceTransport())
    internal constructor(transport: AttendanceTransport) : this(null, transport)

    fun load(): ParticipantHome {
        val api = ParticipantApi(context, transport)
        val profile = api.profile
        val home = api.read("/users/me/home").opt("data") as? JSONObject ?: api.invalid()
        val date = api.string(home, "date")
        if (!date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) || runCatching { LocalDate.parse(date) }.isFailure) api.invalid()
        for (field in listOf("has_attendance", "is_scheduled_off_day", "is_holiday")) if (home.opt(field) !is Boolean) api.invalid()
        val supervision = profile.optJSONObject("supervision")?.opt("under_supervision")
        if (supervision != null && supervision != JSONObject.NULL && supervision !is Boolean) api.invalid()
        var known = true
        val warnings = try {
            val data = api.read("/participant-absence-warnings/me").opt("data") as? JSONArray ?: api.invalid()
            if (data.length() > 1_000) api.invalid()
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
        api.guard()
        return ParticipantHome(api.participantId, date, supervision == true, known, warnings, api.sessionVersion)
    }
}

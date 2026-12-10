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
        api.guard()
        return ParticipantHome(api.participantId, date, supervision == true, known, warnings, api.sessionVersion)
    }
}

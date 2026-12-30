package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Read-only presentation. Dates supplied by Home/server, never device wall time. */
object ParticipantHomePresentation {
    const val LEAVE_POLICY = "Izin hingga 3 hari per periode dibayar. Izin ke-4 dan seterusnya tidak dibayar, tetapi tidak dihitung untuk peringatan atau pemberhentian akibat ketidakhadiran."
    fun lifecycle(profile: JSONObject?, today: String): String {
        if (profile == null) return "UNKNOWN"
        val status = profile.opt("participant_status")
        if (status != null && status != JSONObject.NULL && status !is JSONObject) return "UNKNOWN"
        val info = status as? JSONObject
        if (info?.has("active_internship") == true && info.opt("active_internship") !is Boolean) return "UNKNOWN"
        if (info?.optString("reason") in setOf("WITHDRAWAL", "DROPOUT", "TERMINATED", "ABSENCE_DEACTIVATION")) return "INACTIVE"
        if (info?.opt("active_internship") == false) return "INACTIVE"
        val day = AttendanceHistoryPolicy.profileDate(today)?.takeIf { it.toString() == today } ?: return "UNKNOWN"
        val start = AttendanceHistoryPolicy.profileDate(profile.optString("internship_start_date")) ?: return "UNKNOWN"
        val end = AttendanceHistoryPolicy.profileDate(profile.optString("internship_end_date")) ?: return "UNKNOWN"
        if (end < start || profile.optString("user_type") != "peserta") return "UNKNOWN"
        return when { day < start -> "UPCOMING"; day > end -> "INACTIVE"; else -> "ACTIVE" }
    }
    fun label(profile: JSONObject?, today: String): String = when (profile?.optJSONObject("participant_status")?.optString("reason")) {
        "WITHDRAWAL" -> "Mengundurkan diri"
        "DROPOUT", "TERMINATED", "ABSENCE_DEACTIVATION" -> "Diberhentikan"
        else -> when (lifecycle(profile, today)) { "ACTIVE" -> "Aktif"; "UPCOMING" -> "Belum dimulai"; "INACTIVE" -> "Tidak aktif"; else -> "Status belum terverifikasi" }
    }
    fun reason(profile: JSONObject?): String = when (profile?.optJSONObject("participant_status")?.optString("reason")) {
        "WITHDRAWAL" -> "Status magang Anda sudah berakhir karena pengunduran diri."
        "DROPOUT" -> "Status magang Anda sudah berakhir karena dropout."
        "TERMINATED" -> AttendanceHistoryPolicy.profileDate(profile?.optJSONObject("participant_status")?.optString("effective_at").orEmpty())?.let { "Anda diberhentikan oleh penyelenggara pada $it." } ?: "Anda diberhentikan oleh penyelenggara."
        "ABSENCE_DEACTIVATION" -> "Status magang dinonaktifkan karena ketidakhadiran mencapai 5 hari berturut-turut atau 10 hari dalam 1 periode."
        else -> "Status magang Anda sudah tidak aktif."
    }
    fun leaveKey(account: String, profile: JSONObject?, today: String): String {
        if (account.isBlank() || lifecycle(profile, today) != "ACTIVE") return ""
        val period = AttendanceHistoryPolicy.periods(profile!!.optString("internship_start_date"), profile.optString("internship_end_date"))
            .firstOrNull { today >= it.start && today <= it.end } ?: return ""
        return "leave:" + MessageDigest.getInstance("SHA-256").digest(JSONArray(listOf(account, period.start, period.end, LEAVE_POLICY)).toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

/** What the "Hari Ini" card may say. Old or missing data stays unknown; it is never turned into "belum diisi". */
internal object HomeStatusPolicy {
    private val terminal = setOf("complete", "off_day")

    /**
     * [cached] is the widget's own status: verified by the server for today, and "pending" only while that check is under
     * 45 minutes old. While [refreshing] it stays in view instead of a waiting screen.
     */
    fun resolve(refreshing: Boolean, cached: String, lifecycle: String, home: ParticipantHome?, date: String, clockKnown: Boolean): String {
        if (refreshing) return when {
            !clockKnown || date.isEmpty() -> "loading"
            lifecycle == "UPCOMING" -> "upcoming"
            lifecycle == "INACTIVE" -> "inactive"
            cached in terminal -> cached
            home != null && home.date == date && home.hasAttendance == true -> "complete"
            // The survey gate is not part of the widget's data, so "belum diisi" needs this session's own earlier answer.
            cached == "pending" && lifecycle == "ACTIVE" && home != null && home.date == date && home.surveyBlocked != null ->
                if (home.surveyBlocked) "survey" else "pending"
            else -> "loading"
        }
        return when {
            lifecycle == "UPCOMING" -> "upcoming"
            lifecycle == "INACTIVE" -> "inactive"
            // Recorded attendance or an official day off holds for the rest of the day, also when the connection fails.
            home == null && clockKnown && cached in terminal -> cached
            lifecycle != "ACTIVE" || home == null || home.date != date || home.hasAttendance == null || home.offDay == null -> "unknown"
            home.offDay -> "off_day"
            home.hasAttendance -> "complete"
            home.surveyBlocked == true -> "survey"
            home.surveyBlocked == null || !clockKnown -> "unknown"
            else -> "pending"
        }
    }

    /** When the shown status was last confirmed. Empty for states that claim nothing about today's report. */
    fun checkedLine(status: String, time: String?, refreshing: Boolean, verifiedNow: Boolean): String = when {
        time == null || status !in setOf("complete", "off_day", "pending", "survey") -> ""
        refreshing -> "Dicek $time, sedang diperbarui…"
        verifiedNow -> "Dicek $time"
        else -> "Dicek $time, belum bisa diperbarui"
    }
}

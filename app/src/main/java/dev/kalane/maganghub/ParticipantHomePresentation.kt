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

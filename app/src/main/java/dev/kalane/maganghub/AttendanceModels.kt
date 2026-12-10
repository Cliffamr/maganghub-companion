package dev.kalane.maganghub

import org.json.JSONObject

/** The server-backed state consumed by the native attendance form. */
data class AttendanceSnapshot(
    val date: String,
    val profile: JSONObject,
    val attendance: JSONObject?,
    val log: JSONObject?,
    val home: JSONObject?,
    val surveyBlocked: Boolean,
    val editable: Boolean,
    val blockReason: String,
    val sessionVersion: Long
)

data class AttendanceInput(
    val status: String,
    val activity: String,
    val lesson: String,
    val obstacles: String,
    val leaveReason: String,
    val confirmed: Boolean,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationElapsedMs: Long? = null
)

data class AttendanceDay(
    val date: String,
    val status: String,
    val logState: String,
    val note: String,
    val approvalStatus: String = ""
)

data class AttendanceHistorySnapshot(
    val periods: List<AttendancePeriod>,
    val periodIndex: Int,
    val profile: JSONObject,
    val today: String,
    val days: List<AttendanceDay>,
    val holidays: Set<String>,
    val sessionVersion: Long
)

data class SubmitResult(
    val confirmed: Boolean,
    val uncertain: Boolean,
    val message: String
)

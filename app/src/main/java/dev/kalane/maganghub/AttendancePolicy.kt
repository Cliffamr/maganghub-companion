package dev.kalane.maganghub

import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Pure attendance trust-boundary rules; it never reads device time or network state. */
object AttendancePolicy {
    private val iso = DateTimeFormatter.ISO_LOCAL_DATE
    private val endedReasons = setOf("WITHDRAWAL", "DROPOUT", "TERMINATED", "ABSENCE_DEACTIVATION")
    private val statuses = setOf("PRESENT", "ON_LEAVE", "ABSENT")
    private const val MIN_TEXT = 100
    private const val MAX_LOCATION_AGE_MS = 60_000L

    fun errors(snapshot: AttendanceSnapshot, input: AttendanceInput, nowElapsedMs: Long): List<String> {
        val errors = ArrayList<String>(4)
        if (!snapshot.editable) errors += snapshot.blockReason.ifBlank { "Laporan belum dapat diubah." }
        if (!input.confirmed) errors += "Konfirmasi pemeriksaan laporan diperlukan."
        if (input.status !in statuses) errors += "Status kehadiran tidak valid."

        val existingLog = snapshot.log?.optString("state") in setOf("DRAFT", "NEEDS_REVISION") &&
            !snapshot.log?.optString("id").isNullOrBlank()
        val storedStatus = snapshot.attendance?.optString("status").orEmpty()
        if (existingLog && storedStatus.isNotEmpty() && input.status != storedStatus) {
            errors += "Status kehadiran pada perbaikan tidak dapat diubah."
        }
        if (input.status == "PRESENT") {
            if (input.activity.trim().length < MIN_TEXT) errors += "Uraian aktivitas minimal 100 karakter."
            if (input.lesson.trim().length < MIN_TEXT) errors += "Pembelajaran minimal 100 karakter."
            if (input.obstacles.trim().length < MIN_TEXT) errors += "Kendala minimal 100 karakter."
            if (!existingLog && !validLocation(input, nowElapsedMs)) {
                errors += "Lokasi perangkat yang valid dan masih baru diperlukan."
            }
        } else if (input.status == "ON_LEAVE" && input.leaveReason.trim().length < MIN_TEXT) {
            errors += "Alasan tidak hadir minimal 100 karakter."
        }
        return errors
    }

    fun isEditable(
        profile: JSONObject,
        date: String,
        today: String,
        attendance: JSONObject?,
        log: JSONObject?,
        holiday: Boolean,
        surveyBlocked: Boolean
    ): Boolean {
        val selected = parseDate(date) ?: return false
        val current = parseDate(today) ?: return false
        if (surveyBlocked || holiday || selected.isAfter(current)) return false
        if (!activeParticipant(profile, current)) return false
        val start = internshipDate(profile.optString("internship_start_date")) ?: return false
        val end = internshipDate(profile.optString("internship_end_date")) ?: return false
        if (selected.isBefore(start) || selected.isAfter(end)) return false

        val logState = log?.optString("state").orEmpty()
        if (selected != current) return logState == "NEEDS_REVISION" && !log?.optString("id").isNullOrBlank()
        if (logState == "NEEDS_REVISION" || logState == "DRAFT") return !log?.optString("id").isNullOrBlank()
        return attendance?.optString("status") == "ABSENT" || attendance == null && log == null
    }

    private fun activeParticipant(profile: JSONObject, today: LocalDate): Boolean {
        if (profile.optString("user_type").lowercase() != "peserta") return false
        val rawStatus = profile.opt("participant_status")
        if (rawStatus != null && rawStatus != JSONObject.NULL && rawStatus !is JSONObject) return false
        val participantStatus = rawStatus as? JSONObject
        if (participantStatus?.has("active_internship") == true && participantStatus.opt("active_internship") != true) return false
        if (endedReasons.contains(participantStatus?.optString("reason"))) return false
        val start = internshipDate(profile.optString("internship_start_date")) ?: return false
        val end = internshipDate(profile.optString("internship_end_date")) ?: return false
        return !today.isBefore(start) && !today.isAfter(end)
    }

    private fun validLocation(input: AttendanceInput, nowElapsedMs: Long): Boolean {
        val latitude = input.latitude ?: return false
        val longitude = input.longitude ?: return false
        val sampled = input.locationElapsedMs ?: return false
        if (!latitude.isFinite() || !longitude.isFinite()) return false
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return false
        if (sampled < 0L || nowElapsedMs < sampled) return false
        return nowElapsedMs - sampled <= MAX_LOCATION_AGE_MS
    }

    private fun internshipDate(value: String): LocalDate? {
        parseDate(value)?.let { return it }
        // Official frontend uses the calendar prefix. Validate ISO first, never accept trailing garbage.
        return try { java.time.OffsetDateTime.parse(value); parseDate(value.take(10)) }
        catch (_: DateTimeParseException) {
            try { java.time.LocalDateTime.parse(value); parseDate(value.take(10)) }
            catch (_: DateTimeParseException) { null }
        }
    }

    private fun parseDate(value: String?): LocalDate? = try {
        if (value == null || !Regex("\\d{4}-\\d{2}-\\d{2}").matches(value)) null
        else LocalDate.parse(value, iso)
    } catch (_: DateTimeParseException) {
        null
    }
}

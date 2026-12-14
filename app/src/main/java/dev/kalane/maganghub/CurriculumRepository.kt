package dev.kalane.maganghub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

internal data class CurriculumMaterial(val subject: String, val typeLabel: String, val monthLabel: String, val durationLabel: String, val description: String)
internal data class CurriculumSnapshot(val periods: List<AttendancePeriod>, val selectedIndex: Int, val materials: List<CurriculumMaterial>, val focus: String, val state: String, val sessionVersion: Long, val clockKnown: Boolean)

internal class CurriculumRepository private constructor(private val context: Context?, private val transport: AttendanceTransport) {
    constructor(context: Context) : this(context.applicationContext, RenewingTransport.forContext(context))
    internal constructor(transport: AttendanceTransport) : this(null, transport)

    fun load(period: String?): CurriculumSnapshot {
        // Keep the shared session/role boundary even when distinguishing curriculum 404.
        var notFound = false
        val api = ParticipantApi(context, object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                val response = transport.execute(request)
                if (request.path.endsWith("/curriculum") && response.status == 404 && !response.authenticationRequired) {
                    notFound = true
                    return AttendanceResponse(200, "{\"data\":{\"curriculum\":{\"materials\":[]}}}")
                }
                return response
            }
        })
        val profile = api.profile
        val periods = CurriculumPeriods.from(profile)
        val today = context?.let { AppState(it).today() }.orEmpty()
        val index = CurriculumPeriods.index(periods, period, today)
        fun snapshot(materials: List<CurriculumMaterial>, focus: String, state: String) =
            CurriculumSnapshot(periods, index, materials, focus, state, api.sessionVersion, today.isNotEmpty())
        val own = CurriculumPeriods.pathId(api.participantId)
        if (periods.isEmpty()) { api.guard(); return snapshot(emptyList(), "", "NO_PERIOD") }
        val data = api.read("/participants/$own/periods/${periods[index].start}/curriculum").opt("data") as? JSONObject ?: api.invalid()
        api.requireOwner(data, "participant_id", api.participantId)
        val curriculum = data.opt("curriculum") as? JSONObject ?: api.invalid()
        api.requireOwner(curriculum, "participant_id", api.participantId)
        val raw = curriculum.opt("materials") as? JSONArray ?: api.invalid()
        val materials = (0 until raw.length()).map { i ->
            val row = raw.opt(i) as? JSONObject ?: api.invalid()
            CurriculumPeriods.id(row.opt("id"))
            val subject = row.opt("subject") as? String ?: api.invalid()
            val type = row.opt("type") as? String ?: api.invalid()
            fun number(key: String): Int {
                val n = row.opt(key) as? Number ?: api.invalid()
                return n.toString().toIntOrNull()?.takeIf { it >= 0 } ?: api.invalid()
            }
            val min = number("duration_days_min"); val max = number("duration_days_max")
            if (max < min) api.invalid()
            val month = if (row.isNull("month")) 0 else number("month")
            CurriculumMaterial(subject, when (type.trim().lowercase(java.util.Locale.ROOT)) {
                "theory", "teori" -> "Teori"
                "practice", "practical", "praktik" -> "Praktik"
                else -> type
            }, if (month == 0) "Semua periode" else "Bulan ke-$month", if (min == max) "$min hari" else "$min–$max hari", CurriculumPeriods.text(row, "description"))
        }
        val focus = if (data.isNull("learning_focus")) "" else {
            val obj = data.opt("learning_focus") as? JSONObject ?: api.invalid()
            api.requireOwner(obj, "participant_id", api.participantId)
            CurriculumPeriods.text(obj, "content")
        }
        api.guard()
        return snapshot(materials, focus, if (notFound) "NOT_AVAILABLE" else if (materials.isEmpty()) "EMPTY" else "READY")
    }
}

/** Existing original-start period helper; unknown account time explicitly chooses first. */
internal object CurriculumPeriods {
    fun from(profile: JSONObject): List<AttendancePeriod> = AttendanceHistoryPolicy.periods(text(profile, "internship_start_date"), text(profile, "internship_end_date"))
    fun index(periods: List<AttendancePeriod>, requested: String?, today: String): Int {
        val explicit = requested?.takeIf { it.matches(Regex("[1-9][0-9]*")) }?.toIntOrNull()?.minus(1)
        return explicit?.takeIf { it in periods.indices } ?: if (today.isEmpty()) 0 else AttendanceHistoryPolicy.index(periods, today)
    }
    fun text(row: JSONObject, key: String): String = if (row.isNull(key)) "" else row.opt(key) as? String ?: invalid()
    fun id(value: Any?): String {
        val id = when (value) { is String -> value; is Number -> value.toString(); else -> invalid() }
        if (id.isBlank() || id.length > 256) invalid()
        return id
    }
    fun pathId(value: String): String {
        if (value.isBlank() || value.length > 256 || value == "." || value.contains("..") || value.any { it == '/' || it == '\\' || it.isISOControl() }) invalid()
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
    fun invalid(): Nothing = throw AttendanceRepositoryException("Data resmi belum dapat diverifikasi lengkap. Coba muat ulang.")
}

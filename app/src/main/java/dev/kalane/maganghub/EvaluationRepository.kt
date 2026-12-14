package dev.kalane.maganghub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class EvaluationCurriculum(val subject: String, val gradeLabel: String)
internal data class EvaluationReport(val start: String, val end: String, val yearMonth: String, val statusLabel: String, val gradeLabels: List<String>, val curriculum: List<EvaluationCurriculum>, val focus: String, val feedback: String, val completion: String)
internal data class EvaluationFinal(val gradeLabel: String, val recordedAt: String, val mentor: String)
internal data class EvaluationSnapshot(val periods: List<AttendancePeriod>, val selectedIndex: Int, val reports: List<EvaluationReport>, val report: EvaluationReport?, val finalState: String, val finalAssessment: EvaluationFinal?, val finalError: String, val reminder: String, val sessionVersion: Long, val today: String)

internal class EvaluationRepository private constructor(private val context: Context?, private val transport: AttendanceTransport) {
    constructor(context: Context) : this(context.applicationContext, RenewingTransport.forContext(context))
    internal constructor(transport: AttendanceTransport) : this(null, transport)
    private lateinit var api: ParticipantApi
    private var enrollment = ""
    private var mentor = ""
    private var finalLoaded = false
    private var finalValue: EvaluationFinal? = null
    private var finalError = ""
    private var finalAuthenticationRequired = false

    fun load(period: String?): EvaluationSnapshot {
        // Monthly null is the documented empty envelope; all other malformed shapes fail closed.
        api = ParticipantApi(context, object : AttendanceTransport {
            override fun execute(request: AttendanceRequest): AttendanceResponse {
                val response = transport.execute(request)
                if (request.path == "/final-assessments") finalAuthenticationRequired = response.status == 401 || response.status == 403 || response.authenticationRequired
                if (request.path != "/monthly-reports" || response.status !in 200..299 || response.body.length > 1_048_576) return response
                val root = try { JSONObject(response.body) } catch (_: Exception) { return response }
                if (root.has("data") && root.isNull("data")) return response.copy(body = root.put("data", JSONArray()).toString())
                return response
            }
        })
        val profile = api.profile
        val own = api.participantId
        mentor = CurriculumPeriods.text(profile, "mentor_name").trim()
        enrollment = if (profile.isNull("program_participant_id")) "" else CurriculumPeriods.id(profile.opt("program_participant_id"))
        val periods = CurriculumPeriods.from(profile)
        val today = context?.let { AppState(it).today() }.orEmpty()
        val selected = CurriculumPeriods.index(periods, period, today)
        finalLoaded = false; finalValue = null; finalError = ""
        val reports = if (periods.isEmpty()) emptyList() else api.list("/monthly-reports", mapOf("participant_id" to own)).map(::parseReport)
        api.guard()
        return select(EvaluationSnapshot(periods, selected, reports, null, "HIDDEN", null, "", "", api.sessionVersion, today), selected)
    }

    fun select(snapshot: EvaluationSnapshot, index: Int): EvaluationSnapshot {
        api.guard()
        if (snapshot.sessionVersion != api.sessionVersion) api.invalid()
        if (snapshot.periods.isEmpty()) return snapshot.copy(reminder = "Periode belum tersedia")
        if (index !in snapshot.periods.indices) throw AttendanceRepositoryException("Periode yang dipilih tidak valid.")
        val period = snapshot.periods[index]
        val report = snapshot.reports.firstOrNull {
            if (it.start.isNotEmpty() && it.end.isNotEmpty()) it.start.take(10) == period.start && it.end.take(10) == period.end
            else it.yearMonth.take(7) == period.start.take(7)
        }
        val showFinal = index == snapshot.periods.lastIndex && enrollment.isNotEmpty()
        if (showFinal && !finalLoaded) {
            try {
                val data = api.read("/final-assessments", mapOf("program_participant_id" to enrollment)).opt("data") as? JSONArray ?: api.invalid()
                // Validate every entry's shape but preserve first-record caller semantics, not latest.
                for (i in 0 until data.length()) {
                    val row = data.opt(i) as? JSONObject ?: api.invalid()
                    api.requireOwner(row, "program_participant_id", enrollment)
                    api.requireOwner(row, "participant_id", api.participantId)
                }
                finalValue = if (data.length() == 0) null else data.getJSONObject(0).let {
                    EvaluationFinal(EvaluationText.grade(CurriculumPeriods.text(it, "grade")), EvaluationText.timestamp(CurriculumPeriods.text(it, "recorded_at")), CurriculumPeriods.text(it, "mentor_name").trim().ifBlank { mentor })
                }
                finalError = ""
            } catch (error: Exception) {
                if (finalAuthenticationRequired) throw error
                finalError = if (error is AttendanceRepositoryException) error.message.orEmpty() else "Evaluasi akhir gagal dimuat. Silakan coba lagi."
            }
            finalLoaded = true
        }
        api.guard()
        return snapshot.copy(selectedIndex = index, report = report, finalState = when {
            !showFinal -> "HIDDEN"
            finalError.isNotEmpty() -> "ERROR"
            finalValue == null -> "EMPTY"
            else -> "READY"
        }, finalAssessment = if (showFinal && finalError.isEmpty()) finalValue else null, finalError = if (showFinal) finalError else "", reminder = if (report != null) "" else if (snapshot.today.isEmpty()) "Waktu server belum tersedia; jadwal pengingat belum dapat diverifikasi." else reminder(period, snapshot.today))
    }

    fun retryFinal(snapshot: EvaluationSnapshot): EvaluationSnapshot { finalLoaded = false; return select(snapshot, snapshot.selectedIndex) }

    private fun parseReport(row: JSONObject): EvaluationReport {
        api.requireOwner(row, "participant_id", api.participantId)
        if (row.has("program_participant_id")) api.requireOwner(row, "program_participant_id", enrollment)
        val raw = if (row.isNull("curriculum_assessments")) JSONArray() else row.opt("curriculum_assessments") as? JSONArray ?: api.invalid()
        val curriculum = (0 until raw.length()).map { i ->
            val item = raw.opt(i) as? JSONObject ?: api.invalid()
            CurriculumPeriods.id(item.opt("curriculum_item_id"))
            EvaluationCurriculum(CurriculumPeriods.text(item, "subject").ifBlank { "Materi kurikulum ${i + 1}" }, EvaluationText.grade(CurriculumPeriods.text(item, "grade")))
        }.toMutableList()
        val legacy = CurriculumPeriods.text(row, "curriculum_achievement_grade")
        if (curriculum.isEmpty() && legacy.isNotEmpty()) curriculum += EvaluationCurriculum("Penilaian kurikulum terdahulu", EvaluationText.grade(legacy))
        val state = CurriculumPeriods.text(row, "state")
        val completion = if (state == "COMPLETED") buildString {
            append("Diselesaikan")
            if (mentor.isNotEmpty()) append(" oleh $mentor")
            EvaluationText.timestamp(CurriculumPeriods.text(row, "completed_at")).takeIf { it.isNotEmpty() }?.let { append(" pada $it") }
        } else ""
        return EvaluationReport(CurriculumPeriods.text(row, "start_date"), CurriculumPeriods.text(row, "end_date"), CurriculumPeriods.text(row, "year_month"), when (state) { "COMPLETED" -> "Selesai"; "DRAFT" -> "Draf"; else -> "Belum Diisi" }, EvaluationText.gradeKeys.map { EvaluationText.grade(CurriculumPeriods.text(row, it)) }, curriculum, CurriculumPeriods.text(row, "learning_focus"), CurriculumPeriods.text(row, "mentor_feedback").ifEmpty { "Belum ada komentar dari mentor." }, completion)
    }

    private fun reminder(period: AttendancePeriod, today: String): String {
        val opens = LocalDate.parse(period.end).minusDays(7)
        return if (LocalDate.parse(today) < opens) "Evaluasi belum dapat diisi. Mentor mulai dapat mengisi pada $opens." else "Ingatkan Mentor untuk mengisi evaluasi"
    }
}

internal object EvaluationText {
    val gradeKeys = listOf("attendance_discipline_grade", "attitude_grade", "communication_grade", "initiative_responsibility_grade", "adaptability_grade", "technical_knowledge_grade", "productivity_grade", "teamwork_grade")
    val gradeTitles = listOf("Kehadiran dan disiplin", "Sikap dan perilaku", "Kemampuan komunikasi", "Inisiatif dan tanggung jawab", "Kemampuan adaptasi", "Pengetahuan teknis", "Produktivitas dan ketepatan waktu", "Kerja sama tim")
    fun grade(raw: String): String = when (raw) { "EXCELLENT" -> "Sangat Baik / SB"; "GOOD" -> "Baik / B"; "SUFFICIENT" -> "Cukup / C"; "POOR" -> "Kurang / K"; "" -> "Nilai belum tersedia"; else -> "-" }
    fun timestamp(raw: String): String = if (raw.isEmpty()) "" else try {
        DateTimeFormatter.ofPattern("d MMMM yyyy 'pukul' HH:mm 'WIB'", Locale.forLanguageTag("id-ID")).withZone(ZoneId.of("Asia/Jakarta")).format(Instant.parse(raw))
    } catch (_: Exception) { raw }
}

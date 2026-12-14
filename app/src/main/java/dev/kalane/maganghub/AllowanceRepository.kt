package dev.kalane.maganghub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Participant read model deliberately excludes amount, transfer status, raw account numbers and write capability. */
data class AllowancePeriod(val start: String, val end: String)
data class AllowanceRow(val title: String, val detail: String)
data class AllowanceSnapshot(
    val participantId: String, val sessionVersion: Long, val periods: List<AllowancePeriod>,
    val selectedIndex: Int, val message: String, val rows: List<AllowanceRow>, val surveyPending: Boolean
)

class AllowanceRepository private constructor(private val context: Context?, private val transport: AttendanceTransport) {
    constructor(context: Context) : this(context.applicationContext, RenewingTransport.forContext(context))
    internal constructor(transport: AttendanceTransport) : this(null, transport)

    fun load(periodStart: String? = null, today: String = LocalDate.now(ZoneId.of("Asia/Jakarta")).toString()): AllowanceSnapshot {
        try {
            return loadChecked(periodStart, today).also { context?.let { AllowanceFailureLog(it).clear() } }
        } catch (error: AttendanceRepositoryException) {
            if (!error.retryable) context?.let { AllowanceFailureLog(it).record(AllowanceFailurePolicy.codeOf(error.message)) }
            throw error
        }
    }

    private fun loadChecked(periodStart: String?, today: String): AllowanceSnapshot {
        val api = ParticipantApi(context, transport)
        val profile = api.profile
        val id = api.participantId
        fun snapshot(periods: List<AllowancePeriod>, selected: Int, message: String, rows: List<AllowanceRow> = emptyList(), survey: Boolean = false): AllowanceSnapshot {
            api.guard()
            return AllowanceSnapshot(id, api.sessionVersion, periods, selected, message, rows, survey)
        }
        val start = optionalText(profile, "internship_start_date")
        val end = optionalText(profile, "internship_end_date")
        if (start.isNullOrEmpty() || end.isNullOrEmpty()) return snapshot(emptyList(), -1, "Periode magang belum tersedia; kesiapan belum dapat dipastikan.")
        val first = profileDate(start)
        val last = profileDate(end)
        if (last < first || first.plusYears(10) < last) invalid("profil.periode")
        val periods = mutableListOf<AllowancePeriod>()
        var month = 0L
        while (first.plusMonths(month) <= last) {
            val anchor = first.plusMonths(month)
            val next = first.plusMonths(++month)
            periods += AllowancePeriod(anchor.toString(), minOf(next.minusDays(1), last).toString())
        }
        val date = date(today)
        val selected = if (periodStart != null) periods.indexOfFirst { it.start == periodStart }.also {
            if (it < 0) throw AttendanceRepositoryException("Periode yang dipilih tidak sesuai dengan jadwal peserta.")
        } else periods.indexOfFirst { date >= LocalDate.parse(it.start) && date <= LocalDate.parse(it.end) }
            .takeIf { it >= 0 } ?: if (date < first) 0 else periods.lastIndex
        val period = periods[selected].start
        val schedule = optionalId(profile, "internship_batch_id")?.takeIf { it.isNotBlank() }
            ?: optionalId(profile, "schedule_id").orEmpty()
        fun own(row: JSONObject) {
            for ((key, expected) in mapOf("participant_id" to id, "schedule_id" to schedule, "period_start" to period)) {
                if (!present(row, key)) continue
                val value = optionalId(row, key)
                // The same calendar day may arrive as a timestamp; a different day is still foreign data.
                val actual = if (key == "period_start") AllowanceFailurePolicy.sameDay(value) else value
                if (actual != expected) invalid("milik.$key")
            }
        }
        val claims = claims(api, period)
        val seen = mutableSetOf<String>()
        for (row in claims) {
            own(row)
            if (!seen.add(claimId(row))) invalid("klaim.id_ganda")
        }
        if (claims.isNotEmpty()) {
            val claim = claimId(claims.first())
            val detail = api.read("/payment/claims/$claim").opt("data") as? JSONObject ?: invalid("detail.data")
            own(detail)
            if (present(detail, "id") && claimId(detail) != claim) invalid("detail.id")
            return snapshot(periods, selected, "Pembayaran uang saku telah diajukan", detailRows(detail))
        }
        if (schedule.isEmpty()) return snapshot(periods, selected, "Belum ada pengajuan. Jadwal akun belum lengkap; kesiapan belum dapat dipastikan.")
        val readiness = api.read("/payment/claims/readiness", mapOf("participant_id" to id, "schedule_id" to schedule, "period_start" to period))
            .opt("data")
        if (readiness == null || readiness == JSONObject.NULL) return snapshot(periods, selected, "Belum ada pengajuan; kesiapan belum dapat dipastikan.")
        val data = readiness as? JSONObject ?: invalid("kesiapan.data")
        own(data)
        val rows = readinessRows(data)
        val ready = flag(data, "ready")
        val survey = obj(data, "final_survey")
        val pending = survey != null && flag(survey, "required") == true && flag(survey, "participant_configured") == true && flag(survey, "participant_answered") == false
        val blockers = array(data, "blockers")
        val inconsistent = blockers == null || blockers.length() > 0 || (survey != null && (
            (flag(survey, "required") == true && (flag(survey, "participant_configured") != true || flag(survey, "participant_answered") != true)) ||
            (flag(survey, "mentor_required") == true && (flag(survey, "mentor_configured") != true || flag(survey, "mentor_answered") != true))))
        return snapshot(periods, selected, when {
            ready == true && inconsistent -> "Kesiapan belum dapat dipastikan: status dan persyaratan belum sinkron. Mentor harus mengajukan uang saku; halaman ini hanya baca-saja."
            ready == true -> "Persyaratan menurut data resmi siap. Mentor harus mengajukan uang saku; halaman ini hanya baca-saja."
            ready == false -> "Belum siap menurut data resmi. Mentor harus mengajukan uang saku setelah persyaratan terpenuhi."
            else -> "Kesiapan belum dapat dipastikan. Pengajuan dilakukan Mentor; halaman ini hanya baca-saja."
        }, rows, pending)
    }

    /** First request mirrors participant caller exactly; continuation parameters only follow pagination evidence. */
    private fun claims(api: ParticipantApi, period: String): List<JSONObject> {
        val rows = mutableListOf<JSONObject>()
        var size = 100L
        var expected: Long? = null
        for (page in 1..20) {
            val query = mapOf("period_start" to period) + if (page == 1) emptyMap() else mapOf("page" to "$page", "limit" to "$size")
            val root = api.read("/payment/claims", query)
            val data = root.opt("data") as? JSONArray ?: invalid("klaim.data")
            val meta = obj(root, "pagination") ?: obj(root, "meta")
            fun field(key: String): JSONObject = if (root.has(key)) root else meta ?: root
            fun number(key: String) = integer(field(key), key)
            fun boolean(key: String) = flag(field(key), key)
            val total = number("total")
            if (page == 1) expected = total else if (total != expected) invalid("klaim.total_berubah")
            if (total != null && total > 2_000) invalid("klaim.total_besar")
            number("page")?.let { if (it != page.toLong()) invalid("klaim.halaman") }
            size = minOf(number("page_size") ?: size, number("limit") ?: size)
            if (size !in 1..100 || data.length() > size) invalid("klaim.ukuran_halaman")
            val next = number("next_page")
            if (next != null && next != 0L && next != page + 1L) invalid("klaim.next_page")
            val last = number("last_page") ?: number("total_pages")
            if (last != null && last < page && !(last == 0L && page == 1 && data.length() == 0)) invalid("klaim.last_page")
            val more = boolean("has_more") == true || boolean("hasNext") == true || (next ?: 0L) > 0 || (last ?: page.toLong()) > page
            for (i in 0 until data.length()) rows += data.opt(i) as? JSONObject ?: invalid("klaim.baris")
            if (rows.size > 2_000 || (total != null && rows.size > total)) invalid("klaim.jumlah")
            if (total != null && rows.size.toLong() == total) { if (more) invalid("klaim.masih_ada"); return rows }
            val explicitEnd = boolean("has_more") == false || boolean("hasNext") == false || last == page.toLong() || (root.has("next_page") && next == null)
            if (!more && (total == null && (data.length() < size || explicitEnd))) return rows
            if (explicitEnd && (more || total != null && rows.size < total)) invalid("klaim.tidak_lengkap")
            if (data.length() == 0) invalid("klaim.halaman_kosong")
        }
        invalid("klaim.batas_halaman")
    }

    private fun detailRows(data: JSONObject): List<AllowanceRow> {
        val rows = mutableListOf<AllowanceRow>()
        rows += AllowanceRow("Diajukan Mentor", soft("Waktu belum dapat dipastikan.") {
            optionalText(data, "submitted_at")?.let { timestamp(it, "Asia/Jakarta", "WIB") } ?: "Waktu belum dapat dipastikan."
        })
        val labels = linkedMapOf("total_working_days" to "Total hari kerja", "payable_days" to "Hari dibayar", "present_days" to "Hadir",
            "paid_leave_days" to "Izin dibayar", "absent_days" to "Tidak hadir", "rejected_days" to "Kehadiran ditolak",
            "missing_days" to "Kehadiran belum tercatat", "unpaid_leave_days" to "Izin tidak dibayar", "ineligible_days" to "Hari tidak memenuhi syarat")
        labels.forEach { (key, label) -> rows += AllowanceRow(label, integer(data, key)?.toString() ?: "Belum dapat dipastikan") }
        val total = integer(data, "total_working_days")
        val payable = integer(data, "payable_days")
        rows += AllowanceRow("Hari tidak dibayar", if (total != null && payable != null) maxOf(0L, total - payable).toString() else "Belum dapat dipastikan")
        rows += AllowanceRow("Persentase hari dibayar", if (total != null && payable != null && total > 0) "${java.math.BigInteger.valueOf(payable).multiply(java.math.BigInteger.valueOf(100)).divide(java.math.BigInteger.valueOf(total))}%" else "Belum dapat dipastikan")
        rows += soft(listOf(AllowanceRow("Rekening snapshot", "Belum dapat dipastikan"))) { bankRows(data) }
        rows += soft(emptyList()) { calendarRows(data) }
        return rows
    }

    private fun bankRows(data: JSONObject): List<AllowanceRow> {
        val rows = mutableListOf<AllowanceRow>()
        val bank = obj(data, "bank_account_snapshot") ?: obj(data, "bank_account")
        if (bank != null) {
            val account = optionalText(bank, "account_number")?.takeIf { it.isNotEmpty() } ?: optionalText(bank, "bank_account_number")
            val masked = account?.let { if (it.length <= 4) "••••" else "•••• ${it.takeLast(4)}" } ?: "Nomor belum tersedia"
            rows += AllowanceRow("Rekening snapshot saat diajukan", listOfNotNull(optionalText(bank, "bank_name"), masked,
                optionalText(bank, "account_holder_name") ?: optionalText(bank, "bank_account_holder_name")).joinToString("\n"))
        } else rows += AllowanceRow("Rekening snapshot", "Belum tersedia")
        return rows
    }

    private fun calendarRows(data: JSONObject): List<AllowanceRow> {
        val rows = mutableListOf<AllowanceRow>()
        val calculation = obj(data, "calculation_snapshot")
        val attendance = calculation?.let { obj(it, "attendance") }
        val dateLabels = mapOf("present_dates" to "Tanggal hadir", "paid_leave_dates" to "Tanggal izin dibayar", "unpaid_leave_dates" to "Tanggal izin tidak dibayar",
            "absent_dates" to "Tanggal tidak hadir", "rejected_dates" to "Tanggal kehadiran ditolak", "missing_dates" to "Tanggal belum tercatat")
        attendance?.let { a -> dateLabels.forEach { (key, label) -> dates(a, key)?.let { rows += AllowanceRow(label, it.ifEmpty { "Tidak ada" }) } } }
        calculation?.let { c ->
            dates(c, "ineligible_working_dates")?.let { rows += AllowanceRow("Tanggal tidak memenuhi syarat", it.ifEmpty { "Tidak ada" }) }
            obj(c, "working_day_calendar")?.let { calendar ->
                dates(calendar, "position_off_day_dates")?.let { rows += AllowanceRow("Jadwal libur posisi", it.ifEmpty { "Tidak ada" }) }
                array(calendar, "applied_holidays")?.let { holidays ->
                    val lines = (0 until holidays.length()).map { i ->
                        val holiday = holidays.opt(i) as? JSONObject ?: invalid("detail.libur")
                        date(optionalText(holiday, "date") ?: invalid("detail.libur_tanggal")).toString() + (optionalText(holiday, "name")?.let { ": $it" } ?: "")
                    }.distinct().sorted()
                    rows += AllowanceRow("Hari libur diterapkan", lines.joinToString("\n").ifEmpty { "Tidak ada" })
                }
            }
        }
        return rows
    }

    private fun readinessRows(data: JSONObject): List<AllowanceRow> {
        val blockers = array(data, "blockers")
        val codes = mutableMapOf<String, JSONObject>()
        if (blockers != null) for (i in 0 until blockers.length()) {
            val b = blockers.opt(i) as? JSONObject ?: invalid("kesiapan.blocker")
            val code = optionalText(b, "code")?.takeIf { it.isNotBlank() } ?: invalid("kesiapan.blocker_kode")
            if (codes.put(code, b) != null) invalid("kesiapan.blocker_ganda")
            dates(b, "dates")
        }
        for (code in listOf("PARTICIPANT_PAYMENT_INELIGIBLE", "PARTICIPANT_NOT_ELIGIBLE")) codes[code]?.let { b ->
            return listOf(AllowanceRow(if (code == "PARTICIPANT_PAYMENT_INELIGIBLE") "Peserta tidak dapat dibayar" else "Tidak ada tanggal memenuhi syarat",
                listOfNotNull(optionalText(b, "message"), optionalText(b, "justification")).joinToString("\n")))
        }
        val rows = mutableListOf<AllowanceRow>()
        val known = setOf("ATTENDANCE_PENDING_APPROVAL", "MONTHLY_REPORT_INCOMPLETE", "FINAL_SURVEY_INCOMPLETE", "MENTOR_FINAL_SURVEY_INCOMPLETE",
            "FINAL_SURVEY_NOT_CONFIGURED", "MENTOR_FINAL_SURVEY_NOT_CONFIGURED", "BANK_ACCOUNT_INCOMPLETE", "INTERNSHIP_AGREEMENT_INCOMPLETE", "SUBMISSION_WINDOW_CLOSED", "CLAIM_ALREADY_EXISTS")
        for ((code, label) in mapOf("ATTENDANCE_PENDING_APPROVAL" to "Mentor: persetujuan kehadiran", "MONTHLY_REPORT_INCOMPLETE" to "Mentor: evaluasi bulanan")) {
            codes[code]?.let { rows += AllowanceRow(label, optionalText(it, "message") ?: "Belum selesai; perlu tindakan Mentor.") }
        }
        val survey = obj(data, "final_survey")
        fun surveyRow(required: String, configured: String, answered: String, title: String) {
            if (survey == null) return
            val need = flag(survey, required)
            val configuredValue = flag(survey, configured)
            val answeredValue = flag(survey, answered)
            if (need == true) rows += AllowanceRow(title, when {
                configuredValue != true -> "Konfigurasi belum dapat dipastikan; hubungi Pengelola."
                answeredValue == true -> "Sudah diisi"
                answeredValue == false -> "Belum diisi"
                else -> "Jawaban belum dapat dipastikan"
            })
        }
        surveyRow("required", "participant_configured", "participant_answered", "Survei peserta")
        surveyRow("mentor_required", "mentor_configured", "mentor_answered", "Survei Mentor")
        if (survey == null && ("FINAL_SURVEY_INCOMPLETE" in codes || "MENTOR_FINAL_SURVEY_INCOMPLETE" in codes)) rows += AllowanceRow("Survei", "Status survei belum dapat dipastikan.")
        obj(data, "requirements")?.let { r ->
            for ((key, pair) in mapOf("bank_account" to ("BANK_ACCOUNT_INCOMPLETE" to "Rekening"), "internship_agreement" to ("INTERNSHIP_AGREEMENT_INCOMPLETE" to "Perjanjian magang"))) {
                if (flag(r, key) == true) rows += AllowanceRow(pair.second,
                    if (pair.first in codes) "Belum lengkap; lengkapi di MagangHub resmi." else "Lengkap menurut data resmi.")
            }
        }
        for (code in listOf("FINAL_SURVEY_NOT_CONFIGURED", "MENTOR_FINAL_SURVEY_NOT_CONFIGURED")) codes[code]?.let {
            rows += AllowanceRow("Pengelola: konfigurasi survei", optionalText(it, "message") ?: "Belum dikonfigurasi; hubungi Pengelola.")
        }
        obj(data, "period_end_attendance")?.let { end ->
            if (flag(end, "requires_unpaid_acknowledgement") == true) rows += AllowanceRow("Peringatan tanggal akhir",
                "${date(optionalText(end, "date") ?: invalid("kesiapan.akhir_periode"))}: tidak dibayar bila pengajuan dilanjutkan. Ini bukan persetujuan Anda.")
        }
        codes.filterKeys { it !in known }.forEach { (code, b) -> rows += AllowanceRow("Persyaratan perlu ditinjau: $code", optionalText(b, "message") ?: "Persyaratan belum terpenuhi; hubungi MagangHub.") }
        val window = soft<JSONObject?>(null) { obj(data, "submission_window") }
        rows += AllowanceRow("Jendela pengajuan", window?.let { soft("Waktu pengajuan belum dapat dipastikan.") { windowText(it) } } ?: "Waktu pengajuan belum dapat dipastikan.")
        return rows
    }

    private fun windowText(window: JSONObject): String {
        val open = flag(window, "is_open")
        val zone = when (optionalText(window, "time_zone")) {
            "WIB", "Asia/Jakarta" -> "Asia/Jakarta" to "WIB"
            "WITA", "Asia/Makassar" -> "Asia/Makassar" to "WITA"
            "WIT", "Asia/Jayapura" -> "Asia/Jayapura" to "WIT"
            else -> return "Zona waktu belum dapat dipastikan."
        }
        val start = optionalText(window, "opens_at")?.let { instant(it) }
        val end = optionalText(window, "closes_at")?.let { instant(it) }
        if (open == null || start == null || end == null || end < start) return "Waktu pengajuan belum dapat dipastikan."
        val status = if (open) "terbuka" else if (Instant.now() < start) "belum dibuka" else "sudah ditutup"
        return "Jendela $status\n${timestamp(start.toString(), zone.first, zone.second)} - ${timestamp(end.toString(), zone.first, zone.second)}\nStatus bukan izin mengirim dari halaman peserta."
    }

    private fun claimId(row: JSONObject): String = (optionalId(row, "id") ?: invalid("klaim.id")).also {
        if (!it.matches(Regex("[A-Za-z0-9_-]{1,256}")) || it in setOf("readiness", "preview")) invalid("klaim.id")
    }
    private fun present(o: JSONObject, key: String) = o.has(key) && !o.isNull(key)
    private fun optionalId(o: JSONObject, key: String): String? = if (!present(o, key)) null else when (val value = o.opt(key)) {
        is String -> value.also { if (it.length > 256) invalid("bidang.$key") }
        is Number -> value.toString().takeIf { it.toLongOrNull()?.let { n -> n >= 0 } == true } ?: invalid("bidang.$key")
        else -> invalid("bidang.$key")
    }
    private fun optionalText(o: JSONObject, key: String): String? = if (!present(o, key)) null else (o.opt(key) as? String ?: invalid("bidang.$key")).also { if (it.length > 20_000) invalid("bidang.$key") }
    private fun obj(o: JSONObject, key: String): JSONObject? = if (!present(o, key)) null else o.opt(key) as? JSONObject ?: invalid("bidang.$key")
    private fun array(o: JSONObject, key: String): JSONArray? = if (!present(o, key)) null else o.opt(key) as? JSONArray ?: invalid("bidang.$key")
    private fun flag(o: JSONObject, key: String): Boolean? = if (!present(o, key)) null else o.opt(key) as? Boolean ?: invalid("bidang.$key")
    private fun integer(o: JSONObject, key: String): Long? = if (!present(o, key)) null else
        (o.opt(key).let { raw -> (raw as? Number)?.toString() ?: (raw as? String)?.takeIf { it.matches(Regex("\\d{1,15}")) } })
            ?.toLongOrNull()?.takeIf { it >= 0 } ?: invalid("bidang.$key")
    private fun date(value: String): LocalDate = try {
        if (!value.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) invalid("tanggal")
        LocalDate.parse(value)
    } catch (_: AttendanceRepositoryException) { throw AttendanceRepositoryException(codeMessage("tanggal")) }
    catch (_: Exception) { invalid("tanggal") }
    private fun profileDate(value: String): LocalDate = if (value.length == 10) date(value) else try { OffsetDateTime.parse(value).toLocalDate() } catch (_: Exception) { invalid("profil.tanggal") }
    private fun instant(value: String): Instant? = try { OffsetDateTime.parse(value).toInstant() } catch (_: Exception) { null }
    private fun timestamp(value: String, zone: String, label: String): String = instant(value)?.atZone(ZoneId.of(zone))
        ?.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))?.let { "$it $label" } ?: "Waktu belum dapat dipastikan"
    private fun dates(o: JSONObject, key: String): String? = array(o, key)?.let { a ->
        (0 until a.length()).map { date(a.opt(it) as? String ?: invalid("bidang.$key")).toString() }.distinct().sorted().joinToString("\n")
    }
    private fun codeMessage(code: String) = "Data resmi Uang Saku belum dapat diverifikasi lengkap (kode: $code). Coba muat ulang."
    private fun invalid(code: String): Nothing = throw AttendanceRepositoryException(codeMessage(code))

    /** Optional information rows must not take down the whole screen; identity and ownership checks stay fatal. */
    private fun <T> soft(fallback: T, block: () -> T): T = try { block() } catch (_: AttendanceRepositoryException) { fallback }
}

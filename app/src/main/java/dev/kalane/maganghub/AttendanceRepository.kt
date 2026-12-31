package dev.kalane.maganghub

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import javax.net.ssl.HttpsURLConnection

internal data class AttendanceRequest(
    val path: String,
    val method: String,
    val query: Map<String, String> = emptyMap(),
    val body: JSONObject? = null,
    val credentials: SessionVault.Credentials? = null
)

internal data class AttendanceResponse(
    val status: Int,
    val body: String,
    val authenticationRequired: Boolean = false,
    val setCookies: List<String> = emptyList()
) {
    constructor(status: Int, body: String, authenticationRequired: Boolean) : this(status, body, authenticationRequired, emptyList())
}

internal interface AttendanceTransport {
    fun execute(request: AttendanceRequest): AttendanceResponse
}

internal class AttendanceTransportException(
    val timeout: Boolean,
    cause: Throwable? = null
) : RuntimeException(if (timeout) "Network timeout" else "Network error", cause)

internal class HttpsAttendanceTransport : AttendanceTransport {
    override fun execute(request: AttendanceRequest): AttendanceResponse {
        val connection = try {
            val query = request.query.entries.joinToString("&") {
                "${encode(it.key)}=${encode(it.value)}"
            }
            val url = URL(API_BASE + request.path + if (query.isEmpty()) "" else "?$query")
            require(url.protocol == "https" && url.host == API_HOST)
            (url.openConnection() as? HttpsURLConnection)
                ?: throw IllegalStateException("HTTPS required")
        } catch (error: Exception) {
            throw AttendanceTransportException(error is java.net.SocketTimeoutException, error)
        }
        try {
            connection.requestMethod = request.method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            request.credentials?.accessToken?.takeIf { it.isNotEmpty() }?.let {
                connection.setRequestProperty("Authorization", "Bearer $it")
            }
            if (!request.credentials?.refreshCookie.isNullOrEmpty()) {
                connection.setRequestProperty("Cookie", request.credentials?.refreshCookie)
            }
            request.body?.let { body ->
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val body = readBody(connection, status)
            val authRequired = connection.getHeaderField("X-Authentication-Required")
                ?.equals("true", ignoreCase = true) == true
            val cookies = if (request.path == "/auth/refresh") connection.headerFields.entries
                .filter { it.key?.equals("Set-Cookie", ignoreCase = true) == true }.flatMap { it.value ?: emptyList() } else emptyList()
            return AttendanceResponse(status, body, authRequired, cookies)
        } catch (error: Exception) {
            throw AttendanceTransportException(error is java.net.SocketTimeoutException, error)
        } finally {
            connection.disconnect()
        }
    }

    private fun readBody(connection: HttpURLConnection, status: Int): String {
        val stream = (if (status >= 400) connection.errorStream else connection.inputStream) ?: return ""
        stream.use { input ->
            BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
                val output = StringBuilder()
                val buffer = CharArray(4096)
                while (output.length <= MAX_RESPONSE_CHARS) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    output.append(buffer, 0, count)
                }
                if (output.length > MAX_RESPONSE_CHARS) throw IllegalStateException("Response too large")
                return output.toString()
            }
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private companion object {
        const val API_BASE = "https://monev-api.maganghub.kemnaker.go.id/api/v1"
        const val API_HOST = "monev-api.maganghub.kemnaker.go.id"
        const val TIMEOUT_MS = 10_000
        const val MAX_RESPONSE_CHARS = 1_048_576
    }
}

class AttendanceRepository private constructor(
    private val appContext: Context?,
    private val transport: AttendanceTransport
) {
    constructor(context: Context) : this(context.applicationContext, RenewingTransport.forContext(context))

    /** JVM-only injection point; production callers use the Context constructor. */
    internal constructor(transport: AttendanceTransport) : this(null, transport)

    fun load(date: String? = null): AttendanceSnapshot {
        val requestedDate = date?.takeIf { strictDate(it) }
        if (date != null && requestedDate == null) {
            return blockedSnapshot(date, "Tanggal laporan tidak valid.")
        }
        val session = session() ?: return blockedSnapshot(requestedDate.orEmpty(), "Login resmi diperlukan; kehadiran belum dapat diverifikasi.")
        return try {
            val profileResponse = get("/users/me", session)
            val profile = objectData(ok(profileResponse), "Profil akun")
            val participantId = profile.optString("id").trim()
            require(participantId.isNotEmpty()) { "Profil akun tidak memiliki ID peserta." }

            val clock = getClock(session, profile)
            val today = clock.today
            val selected = requestedDate ?: today
            val home = objectData(ok(get("/users/me/home", session)), "Status beranda")
            val surveyResponse = ok(get("/surveys", session))
            rejectIncomplete(surveyResponse, "Survei")
            val surveys = arrayData(surveyResponse, "Survei")
            val surveyBlocked = surveys.map {
                val type = it.opt("type") as? String ?: throw AttendanceRepositoryException("Respons survei tidak valid.")
                requiredBoolean(it, "blocks_attendance", "Survei") && type == "PARTICIPANT_END_OF_PROGRAM"
            }.any { it }
            val attendanceResponse = ok(get("/attendances", session, mapOf(
                    "participant_id" to participantId,
                    "start_date" to selected,
                    "end_date" to selected,
                    "limit" to "100"
                )))
            rejectIncomplete(attendanceResponse, "Kehadiran")
            val attendance = oneForDate(ownRecords(arrayData(attendanceResponse, "Kehadiran"), participantId), selected)
            val logResponse = ok(get("/daily-logs", session, mapOf(
                    "participant_id" to participantId,
                    "date" to selected,
                    "limit" to "100"
                )))
            rejectIncomplete(logResponse, "Laporan harian")
            val log = oneForDate(ownRecords(arrayData(logResponse, "Laporan harian"), participantId), selected)
            val homeDate = home.optString("date").takeIf { it.isNotBlank() }
                ?: ""
            val hasAttendance = requiredBoolean(home, "has_attendance", "Status kehadiran")
            val todayHoliday = requiredBoolean(home, "is_holiday", "Status libur")
            val todayOff = requiredBoolean(home, "is_scheduled_off_day", "Status jadwal libur")
            val holiday = officialHoliday(session, profile, selected) || (selected == today && (todayHoliday || todayOff))
            val homeMatches = homeDate == today
            val consistent = selected != today || !hasAttendance || attendance != null
            val editable = !surveyBlocked && homeMatches && consistent && AttendancePolicy.isEditable(
                profile, selected, today, attendance, log, holiday = holiday, surveyBlocked = false
            )
            val reason = when {
                surveyBlocked -> "Pengisian dibatasi karena survei akhir program belum selesai."
                !homeMatches || !consistent -> "Data akun belum dapat diverifikasi dengan waktu server."
                !editable && log != null && log.optString("state") in setOf("SUBMITTED", "COMPLETED", "REVISION_SUBMITTED", "APPROVED", "REJECTED") ->
                    "Laporan tanggal ini sudah dikirim. Isi ditampilkan sebagai baca-saja; perubahan hanya tersedia jika diminta revisi."
                !editable && attendance != null && log == null ->
                    "Kehadiran tanggal ini sudah tercatat, tetapi laporan belum tersedia. Periksa riwayat resmi sebelum membuat laporan baru."
                !editable -> "Laporan ini tidak dapat diubah untuk akun atau tanggal tersebut."
                else -> ""
            }
            AttendanceSnapshot(
                selected, profile, attendance, log, home, surveyBlocked, editable,
                reason, session.version
            )
        } catch (error: Exception) {
            blockedSnapshot(requestedDate.orEmpty(), safeMessage(error))
        }
    }

    fun profile(): JSONObject {
        val session = session() ?: throw AttendanceRepositoryException("Login resmi diperlukan.")
        val response = get("/users/me", session)
        return objectData(ok(response), "Profil akun")
    }

    fun history(): List<AttendanceDay> = historySnapshot().days

    fun historySnapshot(periodIndex: Int? = null): AttendanceHistorySnapshot {
        val session = session() ?: throw AttendanceRepositoryException("Login resmi diperlukan; riwayat belum dapat dimuat.")
        return try {
            val profile = objectData(ok(get("/users/me", session)), "Profil akun")
            val participantId = profile.optString("id").trim().also {
                require(it.isNotEmpty()) { "Profil akun tidak memiliki ID peserta." }
            }
            val clock = getClock(session, profile)
            val periods = AttendanceHistoryPolicy.periods(profile.optString("internship_start_date"), profile.optString("internship_end_date"))
            if (periods.isEmpty()) throw AttendanceRepositoryException("Periode magang belum dapat diverifikasi dari profil resmi.")
            val index = periodIndex ?: AttendanceHistoryPolicy.index(periods, clock.today)
            if (index !in periods.indices) throw AttendanceRepositoryException("Periode yang dipilih tidak valid.")
            val start = LocalDate.parse(periods[index].start)
            val end = LocalDate.parse(periods[index].end)
            val attendanceResponse = ok(get("/attendances", session, mapOf(
                "participant_id" to participantId,
                "start_date" to start.toString(),
                "end_date" to end.toString(),
                "limit" to "100"
            )))
            rejectIncomplete(attendanceResponse, "Riwayat kehadiran")
            val attendances = ownRecords(arrayData(attendanceResponse, "Riwayat kehadiran"), participantId)
            val logs = ArrayList<JSONObject>()
            var day = start.withDayOfMonth(1)
            while (!day.isAfter(end)) {
                val response = ok(get("/daily-logs", session, mapOf(
                    "participant_id" to participantId,
                    "date" to day.toString(),
                    "limit" to "100"
                )))
                rejectIncomplete(response, "Riwayat laporan harian")
                logs += ownRecords(arrayData(response, "Riwayat laporan harian"), participantId).filter {
                    it.optString("date").take(7) == day.toString().take(7)
                }
                day = day.plusMonths(1)
            }
            val byDate = LinkedHashMap<String, Pair<JSONObject?, JSONObject?>>()
            attendances.forEach { item ->
                val itemDate = item.optString("date").take(10)
                if (strictDate(itemDate) && !LocalDate.parse(itemDate).isBefore(start) && !LocalDate.parse(itemDate).isAfter(end)) {
                    byDate[itemDate] = item to byDate[itemDate]?.second
                }
            }
            logs.forEach { item ->
                val itemDate = item.optString("date").take(10)
                if (strictDate(itemDate) && !LocalDate.parse(itemDate).isBefore(start) && !LocalDate.parse(itemDate).isAfter(end)) {
                    byDate[itemDate] = byDate[itemDate]?.first to item
                }
            }
            val days = byDate.entries.sortedByDescending { it.key }.map { (date, pair) ->
                val attendance = pair.first
                val log = pair.second
                AttendanceDay(
                    date = date,
                    status = attendance?.optString("status").orEmpty().take(40),
                    logState = log?.optString("state").orEmpty().take(40),
                    note = (attendance?.optString("reviewer_notes")?.takeIf { it.isNotBlank() }
                        ?: log?.optString("reviewer_notes")?.takeIf { it.isNotBlank() }
                        ?: attendance?.optString("leave_reason")?.takeIf { it.isNotBlank() }
                        ?: "").take(512),
                    approvalStatus = attendance?.optString("approval_status").orEmpty().take(40)
                )
            }
            val holidays = officialHolidayDates(session, profile)
            if (!generationMatches(session.version)) throw AttendanceRepositoryException("Sesi berubah; riwayat tidak dipakai.")
            AttendanceHistorySnapshot(periods, index, profile, clock.today, days, holidays, session.version)
        } catch (error: Exception) {
            if (error is AttendanceRepositoryException) throw error
            throw AttendanceRepositoryException(safeMessage(error), error)
        }
    }

    fun submit(snapshot: AttendanceSnapshot, input: AttendanceInput): SubmitResult = serializedSubmit(snapshot, input, null)

    fun submitScheduled(snapshot: AttendanceSnapshot, input: AttendanceInput, authorized: () -> Boolean): SubmitResult =
        serializedSubmit(snapshot, input, authorized)

    private fun serializedSubmit(snapshot: AttendanceSnapshot, input: AttendanceInput, authorized: (() -> Boolean)?): SubmitResult {
        if (!MUTATION_LOCK.tryLock()) return SubmitResult(false, true, "Pengiriman lain masih berlangsung. Periksa riwayat sebelum mencoba lagi.")
        try { return submitOnce(snapshot, input, authorized) } finally { MUTATION_LOCK.unlock() }
    }

    private fun submitOnce(snapshot: AttendanceSnapshot, input: AttendanceInput, authorized: (() -> Boolean)?): SubmitResult {
        if (authorized != null && !authorized()) return SubmitResult(false, false, "Persetujuan pengiriman terjadwal sudah tidak berlaku.")
        if (!input.confirmed) return SubmitResult(false, false, "Konfirmasi pemeriksaan laporan diperlukan.")
        val initial = session() ?: return SubmitResult(false, false, "Login resmi diperlukan; masuk kembali sebelum mengirim.")
        if (snapshot.sessionVersion != initial.version) {
            return SubmitResult(false, false, "Sesi berubah; muat ulang laporan sebelum mengirim.")
        }
        val fresh = load(snapshot.date)
        if (fresh.sessionVersion != initial.version || fresh.profile.optString("id") != snapshot.profile.optString("id")) {
            return SubmitResult(false, false, "Sesi berubah; muat ulang laporan sebelum mengirim.")
        }
        if (authorized != null) {
            val home = fresh.home
            val validLeave = input.status == "ON_LEAVE" && input.leaveReason.length <= 5000 &&
                input.activity.isEmpty() && input.lesson.isEmpty() && input.obstacles.isEmpty()
            if ((input.status != "PRESENT" && !validLeave) || fresh.surveyBlocked || fresh.attendance != null || fresh.log != null ||
                home?.opt("has_attendance") != false || home.opt("is_holiday") != false ||
                home.opt("is_scheduled_off_day") != false || home.optString("date") != fresh.date || !authorized()) {
                return SubmitResult(false, false, "Pengiriman otomatis dibatalkan; data atau persetujuan sudah berubah.")
            }
        }
        val nowElapsed = if (appContext == null) input.locationElapsedMs ?: 0L else SystemClock.elapsedRealtime()
        val errors = AttendancePolicy.errors(fresh, input, nowElapsed)
        if (errors.isNotEmpty()) return SubmitResult(false, false, errors.first())
        val participantId = fresh.profile.optString("id").trim()
        val revision = fresh.log?.optString("state") == "NEEDS_REVISION"
        val draft = fresh.log?.optString("state") == "DRAFT"
        val request = when {
            (revision || draft) && !fresh.log?.optString("id").isNullOrBlank() -> {
                val state = if (revision) "REVISION_SUBMITTED" else "SUBMITTED"
                AttendanceRequest(
                    "/daily-logs/${safePathSegment(fresh.log?.optString("id"))}", "PUT",
                    body = JSONObject().put("date", fresh.date)
                        .put("activity_log", input.activity)
                        .put("lesson_learned", input.lesson)
                        .put("obstacles", input.obstacles)
                        .put("state", state), credentials = initial.credentials
                )
            }
            input.status == "PRESENT" -> AttendanceRequest(
                "/attendances/with-daily-log", "POST",
                body = JSONObject().put("date", fresh.date).put("status", "PRESENT")
                    .put("activity_log", input.activity)
                    .put("lesson_learned", input.lesson)
                    .put("obstacles", input.obstacles)
                    .put("latitude", input.latitude)
                    .put("longitude", input.longitude), credentials = initial.credentials
            )
            input.status == "ON_LEAVE" || input.status == "ABSENT" -> AttendanceRequest(
                "/attendances", "POST",
                body = JSONObject().put("date", fresh.date).put("status", input.status)
                    .put("leave_reason", input.leaveReason)
                    .put("participant_id", participantId), credentials = initial.credentials
            )
            else -> return SubmitResult(false, false, "Status kehadiran tidak valid.")
        }
        synchronized(SessionVault.SESSION_LOCK) {
            if (!generationMatches(initial.version)) {
                return SubmitResult(false, false, "Sesi berubah; muat ulang laporan sebelum mengirim.")
            }
        }
        val mutation = try {
            execute(request, initial.version, authorized)
        } catch (error: DispatchCancelled) {
            return SubmitResult(false, false, "Pengiriman dibatalkan sebelum dikirim; tidak ada permintaan presensi baru.")
        } catch (error: AttendanceTransportException) {
            return verifyAfterUncertainMutation(fresh, input, initial.version)
        } catch (error: Exception) {
            return verifyAfterUncertainMutation(fresh, input, initial.version)
        }
        if (mutation.status >= 500) {
            return verifyAfterUncertainMutation(fresh, input, initial.version)
        }
        if (mutation.status !in 200..299) {
            if (mutation.status == 401 || mutation.status == 403 || mutation.authenticationRequired) {
                return SubmitResult(false, false, "Login resmi kedaluwarsa; masuk kembali diperlukan.")
            }
            return SubmitResult(false, false, sanitizeServerError(mutation))
        }
        return verifyAfterMutation(fresh, input, initial.version)
    }

    private fun verifyAfterUncertainMutation(
        fresh: AttendanceSnapshot,
        input: AttendanceInput,
        version: Long
    ): SubmitResult {
        val verified = try { verifyReadback(load(fresh.date), fresh, input, version) } catch (_: Exception) { false }
        return if (verified) {
            syncCore()
            SubmitResult(true, false, "Laporan berhasil dikonfirmasi dari riwayat akun resmi.")
        } else {
            SubmitResult(false, true, "Pengiriman belum dapat dipastikan; periksa riwayat sebelum mencoba lagi.")
        }
    }

    private fun verifyAfterMutation(
        fresh: AttendanceSnapshot,
        input: AttendanceInput,
        version: Long
    ): SubmitResult {
        val verified = try { verifyReadback(load(fresh.date), fresh, input, version) } catch (_: Exception) { false }
        if (!verified) return SubmitResult(false, true, "Server menerima permintaan, tetapi riwayat belum dapat memastikannya. Periksa riwayat sebelum mencoba lagi.")
        syncCore()
        return SubmitResult(true, false, if (input.status == "PRESENT") "Kehadiran dan laporan berhasil dikonfirmasi." else "Kehadiran berhasil dikonfirmasi.")
    }

    private fun verifyReadback(
        result: AttendanceSnapshot,
        before: AttendanceSnapshot,
        input: AttendanceInput,
        version: Long
    ): Boolean {
        if (!result.editable && result.attendance == null && result.log == null) return false
        if (result.sessionVersion != version || result.date != before.date ||
            result.profile.optString("id") != before.profile.optString("id")) return false
        val attendanceDate = result.attendance?.optString("date").orEmpty().take(10)
        val logDate = result.log?.optString("date").orEmpty().take(10)
        if (attendanceDate.isNotEmpty() && attendanceDate != before.date) return false
        if (logDate.isNotEmpty() && logDate != before.date) return false
        val ownId = before.profile.optString("id")
        if (result.attendance?.has("participant_id") == true && result.attendance.optString("participant_id") != ownId) return false
        if (result.log?.has("participant_id") == true && result.log.optString("participant_id") != ownId) return false
        val status = result.attendance?.optString("status").orEmpty()
        val logState = result.log?.optString("state").orEmpty()
        val revision = before.log?.optString("state") == "NEEDS_REVISION"
        val logTextMatches = result.log != null &&
            result.log.optString("activity_log").trim() == input.activity.trim() &&
            result.log.optString("lesson_learned").trim() == input.lesson.trim() &&
            result.log.optString("obstacles").trim() == input.obstacles.trim()
        return if (revision) {
            result.log?.optString("id") == before.log?.optString("id") &&
                status == input.status && logState == "REVISION_SUBMITTED" && logTextMatches
        } else {
            status == input.status && when (input.status) {
                "PRESENT" -> logState == "SUBMITTED" && logTextMatches
                "ON_LEAVE", "ABSENT" -> result.attendance?.optString("leave_reason").orEmpty() == input.leaveReason
                else -> false
            }
        }
    }

    private fun syncCore() {
        if (appContext == null) return
        try { OfficialApi(appContext).check() } catch (_: Exception) { /* attendance readback remains authoritative */ }
    }

    private fun getClock(session: Session, profile: JSONObject): ServerClock {
        val timed = executeTimed(AttendanceRequest("/system/time", "GET", credentials = session.credentials))
        if (appContext != null) {
            synchronized(SessionVault.SESSION_LOCK) {
                if (!generationMatches(session.version)) throw AttendanceRepositoryException("Sesi berubah; waktu tidak disimpan.")
                val state = AppState(appContext)
                val accepted = state.recordPlacementClock(if (timed.response.status == 200) timed.response.body else "{}",
                    timed.startedElapsed, timed.receivedElapsed, profile)
                if (!accepted) throw AttendanceRepositoryException("Waktu server atau zona lokasi magang belum dapat diverifikasi.")
                val clock = state.serverClock() ?: throw AttendanceRepositoryException("Waktu lokasi magang belum tersedia.")
                return ServerClock(clock.getString("today"), clock.getString("timezone"))
            }
        }
        val response = ok(timed.response)
        val converted = PlacementTimePolicy.convert(response.body, profile)
            ?: throw AttendanceRepositoryException("Zona lokasi magang belum dapat diverifikasi dari profil resmi.")
        // Match AppState's receipt-time anchor; do not add the request duration twice.
        val resolved = ServerClockPolicy.resolve(converted, timed.receivedElapsed, timed.receivedElapsed, true)
            ?: throw AttendanceRepositoryException("Waktu server akun belum dapat diverifikasi.")
        return ServerClock(resolved.getString("today"), resolved.getString("timezone"))
    }

    private fun get(
        path: String,
        session: Session,
        query: Map<String, String> = emptyMap()
    ): AttendanceResponse = execute(
        AttendanceRequest(path, "GET", query, credentials = session.credentials),
        session.version
    )

    private fun execute(request: AttendanceRequest, expectedVersion: Long = sessionVersion(), authorized: (() -> Boolean)? = null): AttendanceResponse {
        synchronized(SessionVault.SESSION_LOCK) {
            if (!generationMatches(expectedVersion)) {
                if (request.method != "GET") throw DispatchCancelled()
                throw AttendanceRepositoryException("Sesi berubah; masuk kembali diperlukan.")
            }
        }
        val actual = synchronized(SessionVault.SESSION_LOCK) {
            if (!generationMatches(expectedVersion)) throw DispatchCancelled()
            if (appContext == null) request else request.copy(credentials = SessionVault(appContext).credentials())
        }
        val response = if (request.method == "GET") executeTimed(actual).response else synchronized(SessionVault.SESSION_LOCK) {
            if (!generationMatches(expectedVersion) || (authorized != null && !authorized())) throw DispatchCancelled()
            val latest = if (appContext == null) actual else actual.copy(credentials = SessionVault(appContext).credentials())
            executeTimed(latest).response
        }
        synchronized(SessionVault.SESSION_LOCK) {
            if (!generationMatches(expectedVersion)) throw AttendanceRepositoryException("Sesi berubah; hasil harus diperiksa pada riwayat akun semula.")
        }
        if (response.status == 401 || response.status == 403 || response.authenticationRequired) {
            throw AttendanceRepositoryException(SessionRejectionPolicy.message("Login resmi kedaluwarsa; masuk kembali diperlukan.", renewalCause()))
        }
        return response
    }

    private fun executeTimed(request: AttendanceRequest): TimedResponse {
        val started = if (appContext == null) 0L else SystemClock.elapsedRealtime()
        return try {
            val response = transport.execute(request)
            val received = if (appContext == null) started else SystemClock.elapsedRealtime()
            TimedResponse(response, started, received)
        } catch (error: AttendanceTransportException) {
            throw error
        } catch (error: Exception) {
            throw AttendanceTransportException(error is java.net.SocketTimeoutException, error)
        }
    }

    private fun session(): Session? {
        if (appContext == null) return Session(0L, null)
        SessionRenewal.prepare(appContext)
        synchronized(SessionVault.SESSION_LOCK) {
            val version = sessionVersion()
            val credentials = SessionVault(appContext).credentials() ?: return null
            return Session(version, credentials)
        }
    }

    private fun renewalCause(): String? = appContext?.let { SessionFailureLog(it).last("renewal") }

    private fun generationMatches(version: Long): Boolean = appContext == null || sessionVersion() == version

    private fun sessionVersion(): Long = appContext?.let { AppState(it).sessionVersion } ?: 0L

    private fun ok(response: AttendanceResponse): AttendanceResponse {
        if (response.status !in 200..299) throw AttendanceRepositoryException(sanitizeServerError(response))
        return response
    }

    private fun objectData(response: AttendanceResponse, label: String): JSONObject {
        val value = dataValue(response.body) as? JSONObject
            ?: throw AttendanceRepositoryException("Respons $label tidak valid.")
        return value
    }

    private fun arrayData(response: AttendanceResponse, label: String): List<JSONObject> {
        val value = dataValue(response.body)
        val array = value as? JSONArray ?: throw AttendanceRepositoryException("Respons $label tidak valid.")
        return buildList(array.length()) {
            for (index in 0 until array.length()) {
                val item = array.opt(index) as? JSONObject
                    ?: throw AttendanceRepositoryException("Respons $label tidak valid.")
                add(item)
            }
        }
    }

    private fun dataValue(raw: String): Any? {
        if (raw.length > MAX_RESPONSE_CHARS) return null
        val root = JSONObject(raw)
        return if (root.has("data")) root.opt("data") else root
    }

    private fun ownRecords(items: List<JSONObject>, ownId: String): List<JSONObject> {
        if (items.any { it.opt("participant_id") !is String || it.getString("participant_id") != ownId }) {
            throw AttendanceRepositoryException("Kepemilikan data akun belum dapat diverifikasi.")
        }
        return items
    }

    private fun officialHoliday(session: Session, profile: JSONObject, date: String): Boolean = date in officialHolidayDates(session, profile)

    private fun officialHolidayDates(session: Session, profile: JSONObject): Set<String> {
        fun code(value: String) = value.replace(".", "").trim()
        var page = 1
        var seen = 0
        val matched = mutableSetOf<String>()
        while (page <= 20) {
            val response = ok(get("/holidays", session, mapOf("page" to page.toString(), "limit" to "100")))
            val records = arrayData(response, "Hari libur")
            for (holiday in records) {
                val day = holiday.opt("date") as? String ?: throw AttendanceRepositoryException("Tanggal libur tidak valid.")
                if (!strictDate(day.take(10))) throw AttendanceRepositoryException("Tanggal libur tidak valid.")
                val scope = holiday.opt("scope") as? String ?: throw AttendanceRepositoryException("Cakupan hari libur tidak valid.")
                val applicable = when (scope) {
                    "NATIONAL" -> true
                    "PROVINCE" -> code(profile.optString("internship_location_province_code")).let { it.isNotEmpty() && it == code(holiday.optString("province_code")) }
                    "REGENCY" -> code(profile.optString("internship_location_regency_code")).let { it.isNotEmpty() && it == code(holiday.optString("regency_code")) }
                    else -> throw AttendanceRepositoryException("Cakupan hari libur tidak dikenal.")
                }
                if (applicable) matched += day.take(10)
            }
            seen += records.size
            val root = JSONObject(response.body)
            val total = root.opt("total")
            if (total != null && (total !is Number || total.toLong() < 0)) throw AttendanceRepositoryException("Metadata libur tidak valid.")
            if (total is Number && seen >= total.toLong()) return matched
            if (total == null) { rejectIncomplete(response, "Hari libur"); return matched }
            if (records.isEmpty()) throw AttendanceRepositoryException("Daftar hari libur tidak lengkap.")
            page++
        }
        throw AttendanceRepositoryException("Daftar hari libur melebihi batas pemeriksaan.")
    }

    private fun oneForDate(items: List<JSONObject>, date: String): JSONObject? =
        items.firstOrNull { it.optString("date").take(10) == date }

    private fun requiredBoolean(value: JSONObject, key: String, label: String): Boolean {
        if (!value.has(key)) throw AttendanceRepositoryException("Respons $label tidak valid.")
        return value.get(key) as? Boolean
            ?: throw AttendanceRepositoryException("Respons $label tidak valid.")
    }

    private fun safePathSegment(value: String?): String {
        val segment = value.orEmpty()
        if (!segment.matches(Regex("[A-Za-z0-9_-]{1,128}"))) {
            throw AttendanceRepositoryException("ID laporan tidak valid.")
        }
        return segment
    }

    private fun rejectIncomplete(response: AttendanceResponse, label: String) {
        val root = JSONObject(response.body)
        val pagination = root.optJSONObject("pagination") ?: root.optJSONObject("meta")
        val hasMore = root.optBoolean("has_more", false) ||
            pagination?.optBoolean("has_more", false) == true ||
            pagination?.optBoolean("hasNext", false) == true ||
            (pagination?.optInt("next_page", 0) ?: 0) > 0
        val count = (dataValue(response.body) as? JSONArray)?.length() ?: 0
        val total = root.opt("total") ?: pagination?.opt("total")
        if (total != null && (total !is Number || total.toLong() < 0)) throw AttendanceRepositoryException("Metadata $label tidak valid.")
        val incomplete = total is Number && total.toLong() > count
        val pageSize = root.optInt("page_size", pagination?.optInt("page_size", 0) ?: 0)
        if (hasMore || incomplete || count >= 100 || (total == null && pageSize > 0 && count >= pageSize)) throw AttendanceRepositoryException("$label melebihi batas 100; gunakan halaman berikutnya dari server.")
    }

    private fun blockedSnapshot(date: String, reason: String): AttendanceSnapshot = AttendanceSnapshot(
        date, JSONObject(), null, null, null, false, false, reason, sessionVersion()
    )

    private fun strictDate(value: String): Boolean {
        return try {
            if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(value)) false
            else { LocalDate.parse(value); true }
        } catch (_: Exception) { false }
    }

    private fun safeMessage(error: Throwable): String = when (error) {
        is AttendanceRepositoryException -> error.message.orEmpty().ifBlank { "Data akun belum dapat diverifikasi." }
        is AttendanceTransportException -> if (error.timeout) "Koneksi berakhir saat menunggu server." else "Data akun belum dapat dimuat; periksa koneksi atau login resmi."
        else -> "Data akun belum dapat diverifikasi; periksa koneksi atau login resmi."
    }

    private fun sanitizeServerError(response: AttendanceResponse): String {
        if (response.status == 401 || response.status == 403 || response.authenticationRequired) return "Login resmi kedaluwarsa; masuk kembali diperlukan."
        return try {
            val root = JSONObject(response.body.take(MAX_RESPONSE_CHARS))
            val data = root.optJSONObject("data") ?: root
            val message = data.optString("message").trim()
            if (message.isNotEmpty()) message.take(512) else "Server menolak pengiriman laporan (${response.status})."
        } catch (_: Exception) { "Server menolak pengiriman laporan (${response.status})." }
    }

    private class DispatchCancelled : Exception()
    private data class Session(val version: Long, val credentials: SessionVault.Credentials?)
    private data class TimedResponse(val response: AttendanceResponse, val startedElapsed: Long, val receivedElapsed: Long)
    private data class ServerClock(val today: String, val timezone: String)

    companion object {
        // ponytail: serialize manual writes process-wide; per-account guards only if multi-account is added.
        private val MUTATION_LOCK = java.util.concurrent.locks.ReentrantLock()
        private const val MAX_RESPONSE_CHARS = 1_048_576
    }
}

internal class AttendanceRepositoryException(message: String, cause: Throwable? = null, val retryable: Boolean = false) : Exception(message, cause)

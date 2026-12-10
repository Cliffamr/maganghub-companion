package dev.kalane.maganghub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class ReviewNotice(val id: String, val title: String, val body: String, val date: String? = null)

data class ReviewMonitorSnapshot(
    val accountId: String,
    val sessionVersion: Long,
    val states: Map<String, String>,
    val notices: Map<String, ReviewNotice>
)

/** Read-only polling, not a native push registration or a complete server event history. */
class ReviewMonitorRepository private constructor(
    private val appContext: Context?,
    private val transport: AttendanceTransport
) {
    constructor(context: Context) : this(context.applicationContext, HttpsAttendanceTransport())
    internal constructor(transport: AttendanceTransport) : this(null, transport)

    fun snapshot(): ReviewMonitorSnapshot {
        val session = synchronized(SessionVault.SESSION_LOCK) {
            if (appContext == null) Session(0L, null)
            else Session(AppState(appContext).sessionVersion,
                SessionVault(appContext).credentials() ?: throw AttendanceRepositoryException("Login resmi diperlukan."))
        }
        val profile = read(session, "/users/me").opt("data") as? JSONObject ?: invalid()
        val accountId = string(profile, "id").also { if (it.isBlank() || it.length > 256) invalid() }
        val start = AttendanceHistoryPolicy.profileDate(string(profile, "internship_start_date")) ?: invalid()
        val end = AttendanceHistoryPolicy.profileDate(string(profile, "internship_end_date")) ?: invalid()
        // ponytail: at most 24 calendar-month reads; longer ranges need an explicit cursor.
        if (end < start || ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)) >= 24) invalid()

        fun reviews(rows: List<JSONObject>, month: LocalDate? = null): Map<String, JSONObject> {
            val result = linkedMapOf<String, JSONObject>()
            for (row in rows) {
                if (string(row, "participant_id") != accountId) invalid()
                val raw = string(row, "date")
                if (!DATE.matches(raw)) invalid()
                val date = try { LocalDate.parse(raw) } catch (_: Exception) { invalid() }
                if (date < start || date > end || (month != null && date.withDayOfMonth(1) != month)) invalid()
                if (result.put(raw, row) != null) invalid()
            }
            return result
        }
        val attendances = reviews(list(session, "/attendances", mapOf(
            "participant_id" to accountId, "start_date" to start.toString(), "end_date" to end.toString()
        )))
        val logs = linkedMapOf<String, JSONObject>()
        var month = start.withDayOfMonth(1)
        while (month <= end) {
            logs.putAll(reviews(list(session, "/daily-logs", mapOf(
                "participant_id" to accountId, "date" to month.toString()
            )), month))
            month = month.plusMonths(1)
        }
        val states = linkedMapOf<String, String>()
        val notices = linkedMapOf<String, ReviewNotice>()
        for (date in (attendances.keys + logs.keys).sorted()) {
            val attendance = attendances[date]
            val approval = optionalString(attendance, "approval_status")
            val status = optionalString(attendance, "status")
            val logState = optionalString(logs[date], "state")
            // Approval is a separate server fact: COMPLETED must not hide an actual approval.
            val state = when {
                logState == "NEEDS_REVISION" -> "revision"
                approval == "REJECTED" -> "rejected"
                approval == "APPROVED" -> if (status == "ON_LEAVE") "approvedLeave" else "approved"
                logState == "REVISION_SUBMITTED" -> "revisionSubmitted"
                approval == "SUBMITTED" || logState == "SUBMITTED" -> "pending"
                else -> "unknown"
            }
            val id = "report:$date"
            states[id] = state
            val title = when (state) {
                "revision" -> "Laporan perlu revisi"
                "rejected" -> "Kehadiran ditolak"
                "approvedLeave" -> "Izin disetujui"
                "approved" -> "Laporan disetujui"
                else -> null
            }
            if (title != null) notices[id] = ReviewNotice(id, title,
                "Status laporan tanggal $date diperbarui. Buka riwayat resmi untuk detail.", date)
        }
        for (row in list(session, "/users/announcements")) {
            val rawId = string(row, "id").also { if (it.isBlank() || it.length > 256) invalid() }
            val title = string(row, "title")
            val content = string(row, "content")
            val type = string(row, "type")
            val enabled = row.opt("enabled") as? Boolean ?: invalid()
            if (!enabled) continue
            val id = "announcement:$rawId"
            val fingerprint = MessageDigest.getInstance("SHA-256")
                .digest(JSONArray(listOf(title, content, type)).toString().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (states.put(id, "announcement:$fingerprint") != null) invalid()
            notices[id] = ReviewNotice(id, plainHtml(title), plainHtml(content))
        }
        // Match the bounded notification store; never report success if it cannot retain this baseline.
        if (states.size > 1_000) invalid()
        return synchronized(SessionVault.SESSION_LOCK) {
            guard(session)
            ReviewMonitorSnapshot(accountId, session.version, states.toMap(), notices.toMap())
        }
    }

    /** Complete every page or throw; never turn a failed/partial read into an empty baseline. */
    private fun list(session: Session, path: String, query: Map<String, String> = emptyMap()): List<JSONObject> {
        val result = arrayListOf<JSONObject>()
        var expectedTotal: Long? = null
        // ponytail: 2,000 rows per source/read; fail closed rather than save a truncated baseline.
        for (page in 1..20) {
            val root = read(session, path, query + mapOf("page" to page.toString(), "limit" to "100"))
            val rows = root.opt("data") as? JSONArray ?: invalid()
            val meta = when {
                root.has("pagination") -> root.opt("pagination") as? JSONObject ?: invalid()
                root.has("meta") -> root.opt("meta") as? JSONObject ?: invalid()
                else -> null
            }
            fun field(name: String): Any? = if (root.has(name)) root.opt(name) else meta?.opt(name)
            fun number(name: String): Long? {
                val raw = field(name) ?: return null
                if (raw !is Number) invalid()
                return raw.toString().toLongOrNull()?.takeIf { it >= 0 } ?: invalid()
            }
            fun flag(name: String): Boolean? = field(name)?.let { it as? Boolean ?: invalid() }
            number("page")?.let { if (it != page.toLong()) invalid() }
            val total = number("total")
            if (page == 1) expectedTotal = total else if (total != expectedTotal) invalid()
            if (total != null && total > 2_000) invalid()
            val pageSize = minOf(number("limit") ?: 100, number("page_size") ?: 100)
            if (pageSize !in 1L..100L || rows.length() > pageSize) invalid()
            val hasMore = flag("has_more")
            val hasNext = flag("hasNext")
            val nextRaw = field("next_page")
            val nextPage = if (nextRaw == JSONObject.NULL) null else number("next_page")
            if (nextPage != null && nextPage != 0L && nextPage != page + 1L) invalid()
            val lastPage = number("last_page") ?: number("total_pages")
            if (lastPage != null && lastPage < page && !(page == 1 && lastPage == 0L && rows.length() == 0)) invalid()
            val more = hasMore == true || hasNext == true || (nextPage ?: 0) > 0 || (lastPage ?: page.toLong()) > page
            for (index in 0 until rows.length()) result += rows.opt(index) as? JSONObject ?: invalid()
            if (total != null) {
                if (result.size > total || (result.size.toLong() == total && more)) invalid()
                if (result.size.toLong() == total) return result
            } else if (!more && (rows.length() < pageSize || hasMore == false || hasNext == false || lastPage == page.toLong())) {
                return result
            }
            if (rows.length() == 0) invalid()
        }
        invalid()
    }

    private fun read(session: Session, path: String, query: Map<String, String> = emptyMap()): JSONObject {
        synchronized(SessionVault.SESSION_LOCK) { guard(session) }
        val response = transport.execute(AttendanceRequest(path, "GET", query, credentials = session.credentials))
        synchronized(SessionVault.SESSION_LOCK) { guard(session) }
        if (response.authenticationRequired || response.status == 401 || response.status == 403) {
            throw AttendanceRepositoryException("Login resmi kedaluwarsa; masuk kembali diperlukan.")
        }
        if (response.status !in 200..299 || response.body.length > 1_048_576) invalid()
        return try { JSONObject(response.body) } catch (_: Exception) { invalid() }
    }

    private fun guard(session: Session) {
        if (appContext != null && (AppState(appContext).sessionVersion != session.version ||
                SessionVault(appContext).credentials() != session.credentials)) {
            throw AttendanceRepositoryException("Sesi berubah; hasil notifikasi diabaikan.")
        }
    }

    private fun string(row: JSONObject, key: String): String = row.opt(key) as? String ?: invalid()
    private fun optionalString(row: JSONObject?, key: String): String =
        if (row == null || !row.has(key) || row.isNull(key)) "" else string(row, key)
    private fun invalid(): Nothing = throw AttendanceRepositoryException("Data notifikasi resmi belum dapat diverifikasi lengkap.")
    private data class Session(val version: Long, val credentials: SessionVault.Credentials?)

    private fun plainHtml(raw: String): String = raw.replace(SCRIPT_STYLE, " ").replace(COMMENT, " ")
        .replace(BLOCK, " ").replace(TAG, "").replace(ENTITY) { match ->
            val entity = match.value.drop(1).dropLast(1).lowercase(java.util.Locale.ROOT)
            when (entity) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> {
                    val code = if (entity.startsWith("#x")) entity.drop(2).toIntOrNull(16) else entity.drop(1).toIntOrNull()
                    if (code == null || code !in 1..0x10ffff || code in 0xd800..0xdfff) " "
                    else String(Character.toChars(code))
                }
            }
        }.replace(SPACE, " ").trim()

    private companion object {
        val DATE = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
        val SCRIPT_STYLE = Regex("""<(script|style)\b[^>]*>.*?(?:</\1\s*>|$)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
        val BLOCK = Regex("""</?(?:p|div|li|br|hr|h[1-6]|tr|td|section|article)\b[^>]*>""", RegexOption.IGNORE_CASE)
        val TAG = Regex("<[^>]*>")
        val ENTITY = Regex("&(?:amp|lt|gt|quot|apos|nbsp|#[0-9]{1,7}|#x[0-9a-f]{1,6});", RegexOption.IGNORE_CASE)
        val SPACE = Regex("""[\s\p{Cc}\p{Cf}\u00a0]+""")
    }
}

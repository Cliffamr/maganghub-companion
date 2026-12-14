package dev.kalane.maganghub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Own-participant session boundary; call on a background executor, never from rendering. */
internal class ParticipantApi(private val context: Context?, private val transport: AttendanceTransport) {
    private val credentials: SessionVault.Credentials?
    val sessionVersion: Long
    init {
        context?.let { SessionRenewal.prepare(it) }
        synchronized(SessionVault.SESSION_LOCK) {
            sessionVersion = context?.let { AppState(it).sessionVersion } ?: 0L
            credentials = if (context == null) null else SessionVault(context).credentials()
                ?: throw AttendanceRepositoryException("Login resmi diperlukan.")
        }
    }

    val profile: JSONObject by lazy {
        val data = read("/users/me").opt("data") as? JSONObject ?: invalid()
        val role = data.opt("user_type") as? String
        if (!role.equals("peserta", ignoreCase = true)) throw AttendanceRepositoryException("Fitur ini hanya untuk akun peserta.")
        val owner = identifier(data.opt("id"))
        if (context != null && credentials != null && !SessionVault(context).bindOwner(sessionVersion, credentials, owner)) {
            throw AttendanceRepositoryException("Sesi akun berubah; muat ulang data.")
        }
        JSONObject(data.toString()).put("user_type", "peserta")
    }
    val participantId: String get() = identifier(profile.opt("id"))

    fun guard() {
        synchronized(SessionVault.SESSION_LOCK) {
            if (context != null && (!SessionVault(context).matches(sessionVersion))) {
                throw AttendanceRepositoryException("Sesi berubah; muat ulang data akun.")
            }
        }
    }

    fun read(path: String, query: Map<String, String> = emptyMap()): JSONObject {
        val current = synchronized(SessionVault.SESSION_LOCK) {
            guard()
            if (context == null) credentials else SessionVault(context).credentials()
        }
        val response = try {
            transport.execute(AttendanceRequest(path, "GET", query, credentials = current))
        } catch (error: AttendanceTransportException) {
            throw AttendanceRepositoryException(if (error.timeout) "Server tidak merespons tepat waktu. Coba sinkronkan lagi."
                else "Tidak dapat terhubung ke server resmi. Periksa koneksi dan coba lagi.", retryable = true)
        }
        guard()
        if (response.status == 401 || response.authenticationRequired) throw AttendanceRepositoryException(SessionRejectionPolicy.message(
            "Sesi resmi tidak diterima (HTTP ${response.status}). Masuk kembali ke SIAPKerja lalu simpan sesi resmi.",
            context?.let { SessionFailureLog(it).last("renewal") }))
        if (response.status == 403) throw AttendanceRepositoryException(
            "Akses data ditolak (HTTP 403). Periksa akses akun melalui login resmi.")
        if (response.status == 429) throw AttendanceRepositoryException(
            "Terlalu banyak permintaan (HTTP 429). Tunggu sebentar sebelum sinkronkan lagi.", retryable = true)
        if (response.status !in 200..299) throw AttendanceRepositoryException(
            "Layanan resmi belum dapat dimuat (HTTP ${response.status}). Coba sinkronkan lagi nanti.", retryable = response.status in 500..599)
        if (response.body.length > 1_048_576) invalid()
        return try { JSONObject(response.body) } catch (_: Exception) { invalid() }
    }

    /** Read every page or fail closed. Never show a partial result as an empty/complete list. */
    fun list(path: String, query: Map<String, String> = emptyMap()): List<JSONObject> {
        val result = mutableListOf<JSONObject>()
        val identities = hashSetOf<String>()
        val records = hashSetOf<String>()
        var totalExpected: Long? = null
        // ponytail: 2,000 records per screen; require a real cursor if the official API exceeds this.
        for (page in 1..20) {
            val root = read(path, query + mapOf("page" to "$page", "limit" to "100"))
            val data = root.opt("data") as? JSONArray ?: invalid()
            val meta = when {
                root.has("pagination") -> root.opt("pagination") as? JSONObject ?: invalid()
                root.has("meta") -> root.opt("meta") as? JSONObject ?: invalid()
                else -> null
            }
            fun field(key: String): Any? = if (root.has(key)) root.opt(key) else meta?.opt(key)
            fun number(key: String): Long? = field(key)?.let {
                if (it == JSONObject.NULL && key == "next_page") null
                else (it as? Number)?.toString()?.toLongOrNull()?.takeIf { n -> n >= 0 } ?: invalid()
            }
            fun flag(key: String): Boolean? = field(key)?.let { it as? Boolean ?: invalid() }
            number("page")?.let { if (it != page.toLong()) invalid() }
            val total = number("total")
            if (page == 1) totalExpected = total else if (total != totalExpected) invalid()
            if (total != null && total > 2_000) invalid()
            val size = minOf(number("page_size") ?: 100, number("limit") ?: 100)
            if (size !in 1L..100L || data.length() > size) invalid()
            val next = number("next_page")
            if (next != null && next != 0L && next != page + 1L) invalid()
            val last = number("last_page") ?: number("total_pages")
            if (last != null && last < page && !(page == 1 && last == 0L && data.length() == 0)) invalid()
            val more = flag("has_more") == true || flag("hasNext") == true || (next ?: 0) > 0 || (last ?: page.toLong()) > page
            val terminal = ((root.has("next_page") || meta?.has("next_page") == true) && (next == null || next == 0L)) ||
                flag("has_more") == false || flag("hasNext") == false || last == page.toLong()
            if (terminal && more) invalid()
            for (index in 0 until data.length()) {
                val row = data.opt(index) as? JSONObject ?: invalid()
                if (row.has("id") && !identities.add(identifier(row.opt("id")))) invalid()
                if (!records.add(canonical(row))) invalid()
                result += row
            }
            if (terminal && total != null && result.size.toLong() != total) invalid()
            if (total != null) {
                if (result.size > total || (result.size.toLong() == total && more)) invalid()
                if (result.size.toLong() == total) return result
            } else if (!more && (data.length() < size || terminal)) return result
            if (data.length() == 0) invalid()
        }
        invalid()
    }

    private fun canonical(value: Any?): String = when (value) {
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(prefix = "{", postfix = "}") { JSONObject.quote(it) + ":" + canonical(value.opt(it)) }
        is JSONArray -> (0 until value.length()).joinToString(prefix = "[", postfix = "]") { canonical(value.opt(it)) }
        else -> JSONArray().put(value).toString().removePrefix("[").removeSuffix("]")
    }
    fun identifier(value: Any?): String {
        val id = when (value) {
            is String -> value
            is Number -> runCatching { value.toString().toBigDecimal().toBigIntegerExact().toString() }.getOrElse { invalid() }
            else -> invalid()
        }
        return id.takeIf { it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) } ?: invalid()
    }
    fun requireOwner(row: JSONObject, key: String, expected: String) {
        if (row.has(key) && identifier(row.opt(key)) != expected) invalid()
    }
    fun string(row: JSONObject, key: String): String = row.opt(key) as? String ?: invalid()
    fun invalid(): Nothing = throw AttendanceRepositoryException("Data resmi belum dapat diverifikasi lengkap. Coba muat ulang.")
}

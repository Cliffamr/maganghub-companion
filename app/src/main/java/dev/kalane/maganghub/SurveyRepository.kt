package dev.kalane.maganghub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest

/** First-party own-session surveys. No paging parameters: the consumer contract has none. */
class SurveyRepository private constructor(private val context: Context?, private val transport: AttendanceTransport) {
    constructor(context: Context) : this(context.applicationContext, HttpsAttendanceTransport())
    internal constructor(transport: AttendanceTransport) : this(null, transport)
    private val api = ParticipantApi(context, transport)
    private var rows = emptyList<JSONObject>()
    private var selected: JSONObject? = null
    private var selectedListId: Any? = null
    private val accountKey by lazy { digest(JSONArray().put(api.profile.get("id")).toString()) }
    private val scope: Any by lazy { if (context == null) transport else accountKey }
    private val prefs = context?.getSharedPreferences("maganghub_survey_dispatch", Context.MODE_PRIVATE)

    data class Submission(val status: String, val message: String)

    /** Explicit foreground action only; dispatch uncertainty survives recreation/process death. No answers on disk. */
    fun submit(data: JSONObject, confirmed: Boolean): Submission {
        if (!confirmed) return Submission("BLOCKED", "Konfirmasi pengiriman diperlukan.")
        try { api.guard() } catch (_: Exception) { return Submission("BLOCKED", "Sesi berubah; muat ulang formulir.") }
        val listId = selectedListId ?: return Submission("BLOCKED", "Pilih survei dari daftar resmi.")
        val key = dispatchKey(listId)
        synchronized(flights) {
            if (active.contains(scope)) return Submission("SENDING", "Pengiriman sedang berlangsung; jangan kirim ulang.")
            val known = flights[scope]?.get(key) ?: prefs?.getString(key, null)
            if (known != null) return outcome(known)
            active.add(scope)
        }
        val saved = selected?.let(::copy) ?: run {
            synchronized(flights) { active.remove(scope) }
            return Submission("BLOCKED", "Muat ulang formulir resmi.")
        }
        var dispatched = false
        var accepted = false
        try {
            val policy = SurveySchemaPolicy(saved.getJSONObject("schema"))
            val errors = policy.validate(data)
            if (errors.isNotEmpty()) return Submission("BLOCKED", errors.joinToString("\n"))
            // Refresh server availability/schema/version; never silently switch versions under an existing draft.
            load()
            val fresh = detail(listId)
            if (identity(fresh.opt("id")) != identity(saved.opt("id")) ||
                identity(fresh.opt("version_id")) != identity(saved.opt("version_id")) ||
                fresh.getJSONObject("schema").toString() != saved.getJSONObject("schema").toString()) {
                selected = null
                return Submission("BLOCKED", "Versi formulir berubah; muat ulang dan periksa kembali jawaban.")
            }
            val body = JSONObject().put("version_id", saved.get("version_id")).put("answers", policy.answers(data))
            if (body.toString().length > 1_048_576) return Submission("BLOCKED", "Jawaban terlalu besar.")
            val request = AttendanceRequest("/surveys/${segment(saved.opt("id"))}/response", "PUT", body = body, credentials = credentials)
            fun dispatch() {
                api.guard()
                // Commit before dispatch: crash here may over-block, but never permits an unsafe duplicate PUT.
                if (prefs != null && !prefs.edit().putString(key, "UNCERTAIN").commit()) throw AttendanceRepositoryException("Status pengiriman tidak dapat diamankan.")
                synchronized(flights) { flights.getOrPut(scope) { mutableMapOf() }[key] = "UNCERTAIN" }
                dispatched = true
                val response = transport.execute(request)
                api.guard()
                accepted = response.status in 200..299 && !response.authenticationRequired
            }
            if (context == null) dispatch() else synchronized(SessionVault.SESSION_LOCK) { dispatch() }
        } catch (_: Exception) {
            if (!dispatched) return Submission("BLOCKED", "Belum dikirim. Muat ulang status/sesi sebelum mencoba kembali.")
        } finally {
            if (!dispatched) synchronized(flights) { active.remove(scope) }
        }
        try {
            val after = load()
            if (after.singleOrNull { identity(it.opt("id")) == identity(listId) }?.opt("state") == "COMPLETED") {
                synchronized(flights) { flights.getOrPut(scope) { mutableMapOf() }[key] = "COMPLETED" }
                prefs?.edit()?.putString(key, "COMPLETED")?.commit()
                return outcome("COMPLETED")
            }
        } catch (_: Exception) {
            // A failed GET cannot turn a possibly committed PUT into a safe retry.
        } finally { synchronized(flights) { active.remove(scope) } }
        try { api.guard(); selected = saved; selectedListId = listId }
        catch (_: Exception) { selected = null; selectedListId = null }
        return Submission("UNCERTAIN", if (accepted) "Server menerima pengiriman, tetapi status COMPLETED belum terverifikasi. Muat ulang status; jangan kirim ulang."
            else "Hasil pengiriman belum pasti. Jawaban tetap di layar; muat ulang status saja, jangan kirim ulang.")
    }

    private fun outcome(status: String) = if (status == "COMPLETED") Submission(status, "Survei selesai. Jawaban tidak dapat diubah.")
        else Submission("UNCERTAIN", "Pengiriman sebelumnya belum terverifikasi. Muat ulang status saja; kirim ulang diblokir.")

    private val credentials: SessionVault.Credentials? = synchronized(SessionVault.SESSION_LOCK) {
        context?.let { SessionVault(it).credentials() }.also { api.guard() }
    }

    fun load(): List<JSONObject> {
        api.guard(); api.profile
        selected = null
        rows = emptyList()
        val root = api.read("/surveys")
        val data = root.opt("data")
        if (data == null || data == JSONObject.NULL) return emptyList()
        val array = data as? JSONArray ?: api.invalid()
        val seen = hashSetOf<String>()
        val result = (0 until array.length()).map {
            val row = array.opt(it) as? JSONObject ?: api.invalid()
            segment(row.opt("id"))
            if (!seen.add(identity(row.opt("id")))) api.invalid()
            copy(row)
        }
        rows = result
        // Only an authoritative COMPLETED read can resolve an uncertain dispatch; AVAILABLE never permits retry.
        result.filter { it.opt("state") == "COMPLETED" }.forEach { row ->
            val key = dispatchKey(row.get("id"))
            synchronized(flights) { flights.getOrPut(scope) { mutableMapOf() }[key] = "COMPLETED" }
            prefs?.edit()?.putString(key, "COMPLETED")?.commit()
        }
        return result.map(::copy)
    }

    fun initial(items: List<JSONObject>): JSONObject? = items.firstOrNull { truthy(it.opt("is_current")) }
        ?: items.firstOrNull { it.opt("state") == "AVAILABLE" } ?: items.firstOrNull()

    fun detail(id: Any): JSONObject {
        api.guard()
        val row = rows.singleOrNull { identity(it.opt("id")) == identity(id) } ?: api.invalid()
        if (row.opt("state") != "AVAILABLE") throw AttendanceRepositoryException("Survei ini belum tersedia atau tidak dapat diubah.")
        selected = null
        val detail = api.read("/surveys/${segment(id)}").opt("data") as? JSONObject ?: api.invalid()
        identity(detail.opt("id")); scalar(detail.opt("version_id"))
        if (detail.opt("schema") !is JSONObject) api.invalid()
        selected = copy(detail)
        selectedListId = row.get("id")
        return copy(detail)
    }

    private fun dispatchKey(id: Any) = "v2:" + digest(JSONArray().put(accountKey).put(id).toString())
    private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    private fun copy(value: JSONObject) = JSONObject(value.toString())
    private fun scalar(value: Any?): Any = when (value) {
        is String -> value.takeIf { it.isNotBlank() && it.length <= 256 } ?: api.invalid()
        is Number -> value.takeIf { it.toDouble().isFinite() } ?: api.invalid()
        else -> api.invalid()
    }
    private fun identity(value: Any?): String = scalar(value).let { "${it.javaClass.simpleName}:$it" }
    private fun segment(value: Any?): String {
        val raw = scalar(value).toString()
        if (raw in setOf(".", "..") || raw.any { it.isISOControl() || it in "/\\?#%" }) api.invalid()
        return URLEncoder.encode(raw, "UTF-8").replace("+", "%20")
    }
    companion object {
        // ponytail: one in-process flight per verified account; persistent status contains no credentials or answers.
        private val flights = java.util.WeakHashMap<Any, MutableMap<String, String>>()
        private val active = hashSetOf<Any>()
        fun truthy(value: Any?): Boolean = when (value) {
            null, JSONObject.NULL -> false
            is Boolean -> value
            is Number -> value.toDouble() != 0.0 && !value.toDouble().isNaN()
            is String -> value.isNotEmpty()
            else -> true
        }
    }
}

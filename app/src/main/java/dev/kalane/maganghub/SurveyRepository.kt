package dev.kalane.maganghub

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** First-party own-session surveys. No paging parameters: the consumer contract has none. */
class SurveyRepository private constructor(private val context: Context?, private val transport: AttendanceTransport) {
    constructor(context: Context) : this(context.applicationContext, HttpsAttendanceTransport())
    internal constructor(transport: AttendanceTransport) : this(null, transport)
    private val api = ParticipantApi(context, transport)
    private var rows = emptyList<JSONObject>()
    private var selected: JSONObject? = null

    fun load(): List<JSONObject> {
        api.profile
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
        return copy(detail)
    }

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
        fun truthy(value: Any?): Boolean = when (value) {
            null, JSONObject.NULL -> false
            is Boolean -> value
            is Number -> value.toDouble() != 0.0 && !value.toDouble().isNaN()
            is String -> value.isNotEmpty()
            else -> true
        }
    }
}

package dev.kalane.maganghub

import android.content.Context

/** Pure rules for the Uang Saku failure code: a fixed-shape label only, never a response value, id, amount or account. */
internal object AllowanceFailurePolicy {
    private val codePattern = Regex("[a-z0-9_.]{1,48}")
    private val dayPattern = Regex("\\d{4}-\\d{2}-\\d{2}")
    private val messageCode = Regex("\\(kode: ([a-z0-9_.]{1,48})\\)")
    private val messageHttp = Regex("HTTP (\\d{3})")

    /** The same calendar day written as a timestamp counts as that day; any other shape is returned unchanged. */
    fun sameDay(value: String?): String? {
        if (value == null || value.length > 40) return value
        if (dayPattern.matches(value)) return value
        return if (value.length > 10 && value[10] == 'T' && dayPattern.matches(value.substring(0, 10))) value.substring(0, 10) else value
    }

    fun codeOf(message: String?): String {
        val text = message.orEmpty()
        messageCode.find(text)?.let { return it.groupValues[1] }
        messageHttp.find(text)?.let { return "http.${it.groupValues[1]}" }
        return "lainnya"
    }

    fun valid(code: String?): Boolean = code != null && codePattern.matches(code)

    fun describe(code: String?, at: Long, now: Long): String? {
        if (!valid(code)) return null
        val age = if (at <= 0L || now < at) "" else when (val minutes = (now - at) / 60_000) {
            0L -> ", baru saja"
            in 1L..59L -> ", $minutes menit lalu"
            else -> ", ${minutes / 60} jam lalu"
        }
        return "kode $code$age"
    }
}

internal class AllowanceFailureLog(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("maganghub_allowance_failure", Context.MODE_PRIVATE)

    fun record(code: String) {
        try {
            if (!AllowanceFailurePolicy.valid(code)) return
            val now = System.currentTimeMillis()
            if (!SessionFailurePolicy.shouldRecord(prefs.getString("code", null), prefs.getLong("at", 0L), code, now)) return
            prefs.edit().putString("code", code).putLong("at", now).apply()
        } catch (_: Exception) { /* Diagnostics must never break the screen. */ }
    }

    fun clear() {
        try { if (prefs.contains("code")) prefs.edit().remove("code").remove("at").apply() } catch (_: Exception) { }
    }

    fun last(): String? = try {
        AllowanceFailurePolicy.describe(prefs.getString("code", null), prefs.getLong("at", 0L), System.currentTimeMillis())
    } catch (_: Exception) { null }
}

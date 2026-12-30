package dev.kalane.maganghub

import android.content.Context
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

class AppState(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun serverClock(): JSONObject? {
        if (prefs.getString("clock_basis", "") != "placement_v1" || prefs.getLong("clock_session", -1) != sessionVersion) return null
        val boot = bootCount()
        return ServerClockPolicy.resolve(prefs.getString("clock_json", "") ?: "",
            prefs.getLong("clock_elapsed", -1), android.os.SystemClock.elapsedRealtime(),
            boot >= 0 && prefs.getInt("clock_boot", -1) == boot)
    }

    fun serverNow(): Long? = serverClock()?.getLong("epoch_ms")

    internal fun recordPlacementClock(raw: String, requestStarted: Long, received: Long, profile: JSONObject): Boolean {
        val converted = PlacementTimePolicy.convert(raw, profile)
        val oldZone = if (prefs.getLong("clock_session", -1) == sessionVersion && prefs.getString("clock_basis", "") == "placement_v1") {
            try { JSONObject(prefs.getString("clock_json", "") ?: "").getJSONObject("data").getString("timezone") } catch (_: Exception) { null }
        } else null
        val newZone = PlacementTimePolicy.zone(profile)
        if (converted == null || (oldZone != null && oldZone != newZone)) {
            prefs.edit().remove("clock_json").remove("clock_basis").apply()
            clearStatus()
            try { AutoSubmitStore(appContext).interrupt("Jadwal dihentikan karena waktu server atau zona lokasi berubah.") } catch (_: Exception) { }
            AutoSubmitScheduler(appContext).cancel()
            if (converted == null) {
                if (enabled) ReminderScheduler(appContext).reschedule()
                return false
            }
        }
        val recorded = recordServerClock(converted, requestStarted, received)
        if (enabled) ReminderScheduler(appContext).reschedule()
        return recorded
    }

    /** Low-level sample recorder; production callers must use recordPlacementClock. */
    internal fun recordServerClock(raw: String, requestStarted: Long, received: Long): Boolean {
        if (received < requestStarted || received - requestStarted > 15_000) return false
        val clock = ServerClockPolicy.resolve(raw, received, received, true) ?: return false
        val boot = bootCount()
        if (boot < 0) return false
        val data = org.json.JSONObject(raw).getJSONObject("data")
        val safe = JSONObject().put("data", JSONObject().put("datetime", data.getString("datetime"))
            .put("timezone", clock.getString("timezone"))).toString()
        prefs.edit().putString("clock_json", safe).putLong("clock_elapsed", received)
            .putInt("clock_boot", boot).putLong("clock_session", sessionVersion).putString("clock_basis", "placement_v1").apply()
        return true
    }

    private fun bootCount(): Int = try {
        android.provider.Settings.Global.getInt(appContext.contentResolver, android.provider.Settings.Global.BOOT_COUNT)
    } catch (_: Exception) { -1 }

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) { prefs.edit().putBoolean(KEY_ENABLED, value).apply() }

    var alarmEnabled: Boolean
        get() = prefs.getBoolean(KEY_ALARM_ENABLED, true)
        set(value) { prefs.edit().putBoolean(KEY_ALARM_ENABLED, value).apply() }

    var startMinute: Int
        get() = prefs.getInt(KEY_START_MINUTE, 480).coerceIn(0, 1439)
        set(value) { prefs.edit().putInt(KEY_START_MINUTE, value.coerceIn(0, 1439)).apply() }

    var endMinute: Int
        get() = prefs.getInt(KEY_END_MINUTE, 1439).coerceIn(0, 1439)
        set(value) { prefs.edit().putInt(KEY_END_MINUTE, value.coerceIn(0, 1439)).apply() }

    /** Home-screen widget style: false = white card, true = transparent over the wallpaper. */
    var widgetClear: Boolean
        get() = prefs.getBoolean(KEY_WIDGET_CLEAR, false)
        set(value) { prefs.edit().putBoolean(KEY_WIDGET_CLEAR, value).apply() }

    var reminderSlots: List<Int>
        get() = ReminderSlots.parse(prefs.getString(KEY_REMINDER_SLOTS, "") ?: "")
        set(value) { prefs.edit().putString(KEY_REMINDER_SLOTS, ReminderSlots.format(value)).apply() }

    val zoneId: String
        get() = serverClock()?.optString("timezone", "") ?: ""

    var snoozeUntil: Long
        get() = prefs.getLong(KEY_SNOOZE_UNTIL, 0L).coerceAtLeast(0L)
        set(value) { prefs.edit().putLong(KEY_SNOOZE_UNTIL, value.coerceAtLeast(0L)).apply() }

    var lastHomeJson: String
        get() = prefs.getString(KEY_HOME_JSON, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_HOME_JSON, HomePayloadParser.sanitize(value) ?: "").apply()
        }

    var lastHttpStatus: Int
        get() = prefs.getInt(KEY_HTTP_STATUS, 0)
        set(value) { prefs.edit().putInt(KEY_HTTP_STATUS, value.coerceIn(0, 999)).apply() }

    var lastCheckedAt: Long
        get() = prefs.getLong(KEY_CHECKED_AT, 0L).coerceAtLeast(0L)
        set(value) { prefs.edit().putLong(KEY_CHECKED_AT, value.coerceAtLeast(0L)).apply() }

    var lastMessage: String
        get() = prefs.getString(KEY_MESSAGE, "Belum diperiksa") ?: "Belum diperiksa"
        set(value) { prefs.edit().putString(KEY_MESSAGE, value.take(512)).apply() }

    var dismissedDate: String
        get() = prefs.getString(KEY_DISMISSED_DATE, "") ?: ""
        set(value) { prefs.edit().putString(KEY_DISMISSED_DATE, value.take(10)).apply() }

    var lastAlarmDate: String
        get() = prefs.getString(KEY_LAST_ALARM_DATE, "") ?: ""
        set(value) { prefs.edit().putString(KEY_LAST_ALARM_DATE, value.take(10)).apply() }

    var sessionVersion: Long
        get() = prefs.getLong(KEY_SESSION_VERSION, 0L).coerceAtLeast(0L)
        set(value) {
            val current = sessionVersion
            if (value > current) prefs.edit().putLong(KEY_SESSION_VERSION, value).apply()
        }

    fun evaluate(now: Long = serverNow() ?: 0L): JSONObject {
        val clock = serverClock() ?: return unknown("server_clock_unavailable")
        val safeNow = now.coerceAtLeast(0L)
        resetDateScopedStatusIfNeeded(safeNow)
        val zoned = Instant.ofEpochMilli(safeNow).atZone(ZoneId.of(clock.getString("timezone"))).toLocalTime()
        val input = JSONObject()
            .put("today", today(safeNow))
            .put("minute_of_day", zoned.hour * 60 + zoned.minute)
            .put("now_ms", safeNow)
            .put("checked_at_ms", lastCheckedAt)
            .put("http_status", lastHttpStatus)
            .put("home_json", lastHomeJson)
            .put("enabled", enabled)
            .put("alarm_enabled", alarmEnabled)
            .put("start_minute", startMinute)
            .put("end_minute", endMinute)
            .put("snooze_until_ms", snoozeUntil)
        return try {
            JSONObject(RustCore.evaluate(input.toString()))
        } catch (_: Throwable) {
            unknown("native_unavailable")
        }
    }

    fun today(now: Long = serverNow() ?: 0L): String {
        val clock = serverClock() ?: return ""
        return Instant.ofEpochMilli(now.coerceAtLeast(0L)).atZone(ZoneId.of(clock.getString("timezone"))).toLocalDate().toString()
    }

    fun clearStatus() {
        prefs.edit()
            .putString(KEY_HOME_JSON, "")
            .putInt(KEY_HTTP_STATUS, 0)
            .putLong(KEY_CHECKED_AT, 0L)
            .putLong(KEY_SNOOZE_UNTIL, 0L)
            .putString(KEY_MESSAGE, "Belum diperiksa")
            .putString(KEY_DISMISSED_DATE, "")
            .putString(KEY_LAST_ALARM_DATE, "")
            .apply()
    }

    fun snooze(minutes: Int = 10) {
        val bounded = minutes.coerceIn(1, 24 * 60)
        val now = serverNow() ?: return
        val duration = bounded.toLong() * 60_000L
        snoozeUntil = if (now > Long.MAX_VALUE - duration) Long.MAX_VALUE else now + duration
    }

    fun cancelSnooze() { snoozeUntil = 0L }

    internal fun bumpSessionVersion() { sessionVersion = sessionVersion + 1L }

    internal fun clearCachedHome() { prefs.edit().putString(KEY_HOME_JSON, "").apply() }

    private fun resetDateScopedStatusIfNeeded(now: Long) {
        val record = HomePayloadParser.parse(lastHomeJson) ?: return
        if (record.date != today(now)) clearStatus()
    }

    internal fun zone(): ZoneId = ZoneId.of(serverClock()?.getString("timezone")
        ?: throw IllegalStateException("Waktu server akun belum tersinkron"))

    private fun unknown(reason: String): JSONObject = JSONObject()
        .put("status", "unknown")
        .put("reason", reason)
        .put("remind", false)
        .put("alarm", false)
        .put("cancel_today", false)
        .put("alarm_minute", 1409)
        .put("interval_minutes", 30)

    private companion object {
        const val PREFS = APP_STATE_PREFERENCES
        const val KEY_ENABLED = "enabled"
        const val KEY_ALARM_ENABLED = "alarm_enabled"
        const val KEY_START_MINUTE = "start_minute"
        const val KEY_END_MINUTE = "end_minute"
        const val KEY_SNOOZE_UNTIL = "snooze_until"
        const val KEY_REMINDER_SLOTS = "reminder_slots"
        const val KEY_WIDGET_CLEAR = "widget_clear"
        const val KEY_HOME_JSON = "home_json"
        const val KEY_HTTP_STATUS = "http_status"
        const val KEY_CHECKED_AT = "checked_at"
        const val KEY_MESSAGE = "message"
        const val KEY_DISMISSED_DATE = "dismissed_date"
        const val KEY_LAST_ALARM_DATE = "last_alarm_date"
        const val KEY_SESSION_VERSION = "session_version"
    }
}

/** SharedPreferences file used by AppState; UI observers must use this exact name. */
const val APP_STATE_PREFERENCES = "maganghub_app_state"

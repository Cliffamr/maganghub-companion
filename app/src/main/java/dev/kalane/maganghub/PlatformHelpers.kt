package dev.kalane.maganghub

import java.net.URI
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal data class HomeRecord(
    val date: String,
    val hasAttendance: Boolean,
    val isScheduledOffDay: Boolean,
    val isHoliday: Boolean
)

internal object HomePayloadParser {
    private const val MAX_BYTES = 1_048_576
    private val datePattern = Regex("\\d{4}-\\d{2}-\\d{2}")

    fun parse(raw: String?): HomeRecord? {
        if (raw == null || raw.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return null
        return try {
            val data = JSONObject(raw).getJSONObject("data")
            val date = data.get("date") as? String ?: return null
            if (!datePattern.matches(date)) return null
            LocalDate.parse(date, DateTimeFormatter.ISO_LOCAL_DATE)
            val attendance = data.get("has_attendance") as? Boolean ?: return null
            val offDay = data.get("is_scheduled_off_day") as? Boolean ?: return null
            val holiday = data.get("is_holiday") as? Boolean ?: return null
            HomeRecord(date, attendance, offDay, holiday)
        } catch (_: Exception) {
            null
        }
    }

    fun sanitize(raw: String?): String? {
        val record = parse(raw) ?: return null
        return JSONObject().put(
            "data",
            JSONObject()
                .put("date", record.date)
                .put("has_attendance", record.hasAttendance)
                .put("is_scheduled_off_day", record.isScheduledOffDay)
                .put("is_holiday", record.isHoliday)
        ).toString()
    }
}

internal object CredentialPolicy {
    private const val MAX_TOKEN_LENGTH = 16_384
    private const val MAX_COOKIE_LENGTH = 16_384

    fun validToken(value: String?): Boolean = value != null && value.isNotEmpty() &&
        value.length <= MAX_TOKEN_LENGTH && value.none { java.lang.Character.isISOControl(it) || it.isWhitespace() }

    // Empty is valid: token-only operation is safer than persisting an unverified cookie snapshot.
    fun validCookie(value: String?): Boolean = value != null && value.length <= MAX_COOKIE_LENGTH &&
        value.none { java.lang.Character.isISOControl(it) }
}

internal object StatusPreservationPolicy {
    fun isCurrentTerminal(record: HomeRecord?, today: String, httpStatus: Int, checkedAt: Long, now: Long): Boolean =
        httpStatus == 200 && record != null && record.date == today &&
            (record.hasAttendance || record.isScheduledOffDay || record.isHoliday) &&
            checkedAt >= 0L && checkedAt <= now
}

internal object OfficialNavigationPolicy {
    private val allowedHosts = setOf(
        "monev.maganghub.kemnaker.go.id",
        "account.kemnaker.go.id",
        "monev-api.maganghub.kemnaker.go.id"
    )

    fun isAllowed(url: String?): Boolean {
        val uri = try { URI(url ?: return false) } catch (_: Exception) { return false }
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.userInfo == null &&
            uri.port == -1 &&
            host in allowedHosts
    }

    fun upgradeOfficialHttp(url: String?): String? {
        val uri = try { URI(url ?: return null) } catch (_: Exception) { return null }
        val host = uri.host?.lowercase() ?: return null
        if (!uri.scheme.equals("http", ignoreCase = true) || uri.userInfo != null ||
            uri.port != -1 || host !in allowedHosts) return null
        return "https" + uri.toASCIIString().substring(uri.scheme.length)
    }

    fun isDashboardUrl(url: String?): Boolean {
        val uri = try { Uri.parse(url ?: return false) } catch (_: Exception) { return false }
        return isAllowed(url) && uri.host?.lowercase() == "monev.maganghub.kemnaker.go.id" &&
            uri.encodedPath == "/dashboard"
    }

    fun isExactAttendanceUrl(url: String?): Boolean {
        val uri = try { Uri.parse(url ?: return false) } catch (_: Exception) { return false }
        return isAllowed(url) && uri.host?.lowercase() == "monev.maganghub.kemnaker.go.id" &&
            uri.encodedPath == "/dashboard/riwayat"
    }

    fun isOfficialHost(urlOrOrigin: String?): Boolean {
        val value = urlOrOrigin ?: return false
        val candidate = if (value.contains("://")) value else "https://$value"
        return isAllowed(candidate)
    }

    fun isExternalTelephoneOrMail(url: String?): Boolean {
        val scheme = try { URI(url ?: return false).scheme?.lowercase() } catch (_: Exception) { null }
        return scheme == "tel" || scheme == "mailto"
    }
}

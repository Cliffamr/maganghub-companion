package dev.kalane.maganghub

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection

class OfficialApi(context: Context) {
    private val appContext = context.applicationContext
    private val state = AppState(appContext)
    private val vault = SessionVault(appContext)

    fun check(refreshSession: Boolean = true): Boolean {
        if (refreshSession) SessionRenewal.prepare(appContext)
        val (version, initialCredentials) = synchronized(SessionVault.SESSION_LOCK) {
            state.sessionVersion to vault.credentials()
        }
        var credentials = initialCredentials
        if (credentials == null) {
            updateFailure(version, 0, "Login resmi diperlukan; kehadiran belum dapat diverifikasi.")
            return false
        }
        var response: HttpResponse? = null
        try {
            response = request("/users/me/home", "GET", credentials)
            if (SessionRejectionPolicy.isRejected(response.status, response.authenticationRequired) && refreshSession && refresh(version, credentials)) {
                credentials = synchronized(SessionVault.SESSION_LOCK) {
                    if (state.sessionVersion == version) vault.credentials() else null
                }
                if (credentials != null) response = request("/users/me/home", "GET", credentials)
            }
            val finalResponse = response ?: throw IllegalStateException("No API response")
            val clockCredentials = credentials ?: return false
            val profileResponse = request("/users/me", "GET", clockCredentials)
            val profile = if (profileResponse.status == 200) try { JSONObject(profileResponse.body).getJSONObject("data") } catch (_: Exception) { JSONObject() } else JSONObject()
            val clockStarted = android.os.SystemClock.elapsedRealtime()
            val clockResponse = request("/system/time", "GET", clockCredentials)
            val clockReceived = android.os.SystemClock.elapsedRealtime()
            return store(version, finalResponse, profile, if (clockResponse.status == 200) clockResponse.body else "{}", clockStarted, clockReceived)
        } catch (_: Exception) {
            updateFailure(
                version,
                response?.status ?: 0,
                "Tidak dapat memverifikasi kehadiran; periksa koneksi atau login resmi."
            )
            return false
        }
    }

    /** The same bookkeeping as [check], for answers a verified account load already holds. */
    internal fun record(version: Long, home: JSONObject, profile: JSONObject, clock: HomeReads.Clock): Boolean =
        store(version, HttpResponse(HttpURLConnection.HTTP_OK, home.toString(), false), profile, clock.body, clock.started, clock.received)

    private fun store(version: Long, home: HttpResponse, profile: JSONObject, clock: String, clockStarted: Long, clockReceived: Long): Boolean {
        synchronized(SessionVault.SESSION_LOCK) {
            if (state.sessionVersion != version) return false
            val synced = state.recordPlacementClock(clock, clockStarted, clockReceived, profile)
            if (!synced && state.serverClock() == null) {
                state.lastMessage = "Waktu server atau zona lokasi magang belum dapat diverifikasi; alarm belum dijadwalkan."
                return false
            }
        }
        val success = handleHome(version, home)
        if (state.enabled && state.serverClock() != null) ReminderScheduler(appContext).reschedule()
        return success
    }

    fun disconnect() {
        val generation = synchronized(SessionVault.SESSION_LOCK) {
            vault.clear()
            SessionRestoreConsent(appContext).revoke()
            SessionFailureLog(appContext).apply { clear("renewal"); record("session", SessionFailure.USER_DISCONNECT) }
            state.bumpSessionVersion()
            state.enabled = false
            appContext.getSharedPreferences("maganghub_review_monitor", Context.MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            ReviewNotificationStore(appContext).clear()
            ReviewNotifications(appContext).cancelAll()
            try { AutoSubmitStore(appContext).clearSchedule() } catch (_: Exception) { /* Revoked session generation still invalidates any remaining encrypted plan. */ }
            try { AttendanceDraftStore(appContext).clear() } catch (_: Exception) { /* Credential and generation guards still prevent queued writes after logout. */ }
            state.clearStatus()
            state.lastMessage = "Sesi lokal terputus; pembersihan WebView sedang berlangsung."
            state.sessionVersion
        }
        ReminderScheduler(appContext).cancel()
        AutoSubmitScheduler(appContext).cancel()
        DatedReportReminder(appContext).cancel()
        Notifications(appContext).cancelDatedReport()
        ReviewMonitorScheduler(appContext).cancel()
        val cleanup = Runnable {
            try {
                val cookies = CookieManager.getInstance()
                cookies.removeAllCookies {
                    val complete = try {
                        cookies.flush()
                        WebStorage.getInstance().deleteAllData()
                        WebView(appContext).apply {
                            clearCache(true)
                            clearHistory()
                            clearFormData()
                            clearSslPreferences()
                            destroy()
                        }
                        true
                    } catch (_: Exception) {
                        false
                    }
                    synchronized(SessionVault.SESSION_LOCK) {
                        if (state.sessionVersion == generation) {
                            state.lastMessage = if (complete) {
                                "Sesi lokal terputus; data WebView dibersihkan."
                            } else {
                                "Sesi lokal terputus; pembersihan WebView tidak lengkap."
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                synchronized(SessionVault.SESSION_LOCK) {
                    if (state.sessionVersion == generation) {
                        state.lastMessage = "Sesi lokal terputus; pembersihan WebView tidak lengkap."
                    }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run()
        else Handler(Looper.getMainLooper()).post(cleanup)
    }

    private fun handleHome(version: Long, response: HttpResponse): Boolean {
        synchronized(SessionVault.SESSION_LOCK) {
            val now = state.serverNow() ?: return false
            if (state.sessionVersion != version) return false
            if (response.status != HttpURLConnection.HTTP_OK) {
                recordFailureLocked(
                    response.status,
                    when (response.status) {
                        401, 403 -> "Login resmi kedaluwarsa; login ulang diperlukan."
                        else -> "Tidak dapat memverifikasi kehadiran; server belum merespons normal."
                    },
                    now
                )
                return false
            }
            val safe = HomePayloadParser.sanitize(response.body)
            if (safe == null) {
                recordFailureLocked(
                    response.status,
                    "Respons resmi tidak valid; kehadiran belum dapat diverifikasi.",
                    now
                )
                return false
            }
            val record = HomePayloadParser.parse(safe)
            if (record == null) {
                recordFailureLocked(
                    response.status,
                    "Respons resmi tidak valid; kehadiran belum dapat diverifikasi.",
                    now
                )
                return false
            }
            if (record.date != state.today(now)) {
                state.clearCachedHome()
                state.lastCheckedAt = now
                state.lastHttpStatus = HttpURLConnection.HTTP_OK
                state.lastMessage = "Tanggal data tidak cocok dengan zona penempatan; kehadiran belum dapat diverifikasi."
                return false
            }
            if (StatusPreservationPolicy.isCurrentTerminal(
                    HomePayloadParser.parse(state.lastHomeJson),
                    state.today(now),
                    state.lastHttpStatus,
                    state.lastCheckedAt,
                    now
                )
            ) return true
            state.lastHomeJson = safe
            state.lastCheckedAt = now
            state.lastHttpStatus = HttpURLConnection.HTTP_OK
            state.lastMessage = when {
                record.hasAttendance -> "Kehadiran tercatat hari ini."
                record.isHoliday || record.isScheduledOffDay -> "Hari libur atau jadwal libur resmi."
                else -> "Kehadiran belum dikonfirmasi."
            }
            return true
        }
    }

    private fun recordFailureLocked(status: Int, message: String, now: Long) {
        if (StatusPreservationPolicy.isCurrentTerminal(
                HomePayloadParser.parse(state.lastHomeJson),
                state.today(now),
                state.lastHttpStatus,
                state.lastCheckedAt,
                now
            )
        ) return
        state.clearCachedHome()
        state.lastHttpStatus = status
        state.lastCheckedAt = now
        state.lastMessage = message
    }

    private fun updateFailure(version: Long, status: Int, message: String) {
        synchronized(SessionVault.SESSION_LOCK) {
            if (state.sessionVersion != version) return
            recordFailureLocked(status, message, state.serverNow() ?: 0L)
        }
    }

    private fun refresh(version: Long, old: SessionVault.Credentials): Boolean {
        if (state.sessionVersion != version) return false
        if (Looper.myLooper() != Looper.getMainLooper()) SessionRenewal.refreshAfterRejection(appContext, old.accessToken)
        return synchronized(SessionVault.SESSION_LOCK) {
            state.sessionVersion == version && vault.credentials()?.accessToken?.let { it != old.accessToken } == true
        }
    }

    private fun request(path: String, method: String, credentials: SessionVault.Credentials): HttpResponse {
        val url = URL(API_BASE + path)
        require(url.protocol == "https" && url.host == API_HOST)
        val connection = (url.openConnection() as? HttpsURLConnection)
            ?: throw IllegalStateException("HTTPS required")
        try {
            connection.requestMethod = method
            if (method == "POST") {
                connection.doOutput = true
                connection.setRequestProperty("Content-Length", "0")
            }
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer ${credentials.accessToken}")
            if (credentials.refreshCookie.isNotEmpty()) {
                connection.setRequestProperty("Cookie", credentials.refreshCookie)
            }
            val status = connection.responseCode
            val body = readBody(connection, status)
            val authRequired = connection.getHeaderField("X-Authentication-Required")
                ?.equals("true", ignoreCase = true) == true
            return HttpResponse(status, body, authRequired)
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
                    val read = reader.read(buffer)
                    if (read < 0) break
                    output.append(buffer, 0, read)
                }
                if (output.length > MAX_RESPONSE_CHARS) throw IllegalStateException("Response too large")
                return output.toString()
            }
        }
    }

    private fun extractToken(body: String): String? {
        if (body.length > MAX_RESPONSE_CHARS) return null
        return try {
            val root = JSONObject(body)
            val direct = root.optString("access_token", "").takeIf { CredentialPolicy.validToken(it) }
                ?: root.optString("token", "").takeIf { CredentialPolicy.validToken(it) }
            if (direct != null) return direct
            val data = root.optJSONObject("data") ?: return null
            data.optString("access_token", "").takeIf { CredentialPolicy.validToken(it) }
                ?: data.optString("token", "").takeIf { CredentialPolicy.validToken(it) }
        } catch (_: Exception) {
            null
        }
    }

    private data class HttpResponse(
        val status: Int,
        val body: String,
        val authenticationRequired: Boolean
    )

    private companion object {
        const val API_BASE = "https://monev-api.maganghub.kemnaker.go.id/api/v1"
        const val API_HOST = "monev-api.maganghub.kemnaker.go.id"
        const val TIMEOUT_MS = 10_000
        const val MAX_RESPONSE_CHARS = 1_048_576
    }
}

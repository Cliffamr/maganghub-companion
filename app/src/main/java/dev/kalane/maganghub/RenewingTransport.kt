package dev.kalane.maganghub

import android.content.Context

/** When the official API says the bearer token is not accepted. */
internal object SessionRejectionPolicy {
    fun isRejected(status: Int, authenticationRequired: Boolean): Boolean =
        status == 401 || (status == 403 && authenticationRequired)

    /** Adds the recorded renewal cause (code label only) so the screen does not blame the connection. */
    fun message(base: String, renewalCause: String?): String =
        if (renewalCause.isNullOrBlank()) base else "$base Penyebab pembaruan token: $renewalCause."
}

/**
 * Retries a rejected **GET** exactly once after the session was renewed. Anything that is not a GET
 * (attendance, report, survey, resignation, logout) passes through untouched and is never repeated.
 * [renew] returns fresh credentials only when the same session generation holds a new token.
 */
internal class RenewingTransport(
    private val delegate: AttendanceTransport,
    private val renew: (rejectedToken: String) -> SessionVault.Credentials?
) : AttendanceTransport {
    override fun execute(request: AttendanceRequest): AttendanceResponse {
        val response = delegate.execute(request)
        val rejected = request.credentials?.accessToken?.takeIf { it.isNotEmpty() }
        if (request.method != "GET" || rejected == null || !SessionRejectionPolicy.isRejected(response.status, response.authenticationRequired)) return response
        val fresh = try { renew(rejected) } catch (_: Exception) { null }
        if (fresh == null || fresh.accessToken.isEmpty() || fresh.accessToken == rejected) return response
        return delegate.execute(request.copy(credentials = fresh))
    }

    companion object {
        fun forContext(context: Context): AttendanceTransport {
            val app = context.applicationContext
            return RenewingTransport(HttpsAttendanceTransport()) { rejected -> SessionRenewal.credentialsAfterRejection(app, rejected) }
        }
    }
}

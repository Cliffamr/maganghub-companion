package dev.kalane.maganghub

import android.content.Context
import java.net.URI
import java.net.URLEncoder

/** HTTP acknowledgement is not proof that an already issued JWT was revoked. */
data class OfficialLogoutResult(val httpStatus: Int?, val localDisconnected: Boolean, val sessionVersion: Long)

/** Explicit account action only. No refresh, retry, role elevation, or remote readback with a revoked token. */
class OfficialLogoutRepository internal constructor(
    private val context: Context?,
    private val transport: AttendanceTransport,
    private val version: () -> Long,
    private val credentials: () -> SessionVault.Credentials?,
    private val disconnect: () -> Unit
) {
    constructor(context: Context) : this(context.applicationContext, HttpsAttendanceTransport())
    internal constructor(context: Context?, transport: AttendanceTransport) : this(context, transport,
        { context?.let { AppState(it).sessionVersion } ?: 0L },
        { context?.let { SessionVault(it).credentials() } },
        { context?.let { OfficialApi(it).disconnect() }; Unit })

    private var used = false

    /** Call off the main thread, only after native confirmation. Always discard the captured local generation. */
    @Synchronized fun logout(confirmed: Boolean): OfficialLogoutResult {
        require(confirmed) { "Konfirmasi keluar diperlukan." }
        check(!used) { "Permintaan keluar sudah diproses." }
        used = true
        val initial = synchronized(SessionVault.SESSION_LOCK) {
            val snapshot = version() to credentials()
            context?.let { SessionVault(it).blockRenewal(snapshot.first) }
            snapshot
        }
        var status: Int? = null
        var local = false
        try {
            val current = synchronized(SessionVault.SESSION_LOCK) {
                version() == initial.first && credentials() == initial.second
            }
            if (current && initial.second != null) {
                status = transport.execute(AttendanceRequest("/auth/logout", "POST", credentials = initial.second)).status
            }
        } catch (_: Exception) {
            // A timeout is uncertain, not success. Continue local invalidation; never log credentials/response bodies.
        } finally {
            synchronized(SessionVault.SESSION_LOCK) {
                // A replacement login must never be erased by the old in-flight logout.
                if (version() == initial.first) {
                    disconnect()
                    local = true
                }
            }
        }
        return OfficialLogoutResult(status, local, version())
    }

    companion object {
        const val LOGGED_OUT_URL = "https://monev.maganghub.kemnaker.go.id/logged-out"
        val SSO_LOGOUT_URL: String = "https://account.kemnaker.go.id/auth/logout?continue=" +
            URLEncoder.encode(LOGGED_OUT_URL, "UTF-8")

        /** Narrower than the shared official-host allowlist: no dashboard, API host, ports, userinfo or arbitrary continue. */
        @JvmStatic fun isAllowedSsoNavigation(url: String?): Boolean = try {
            val uri = URI(url ?: "")
            OfficialNavigationPolicy.isAllowed(url) && uri.rawFragment == null &&
                (url == SSO_LOGOUT_URL || url == LOGGED_OUT_URL)
        } catch (_: Exception) { false }
    }
}

package dev.kalane.maganghub

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.webkit.CookieManager
import org.json.JSONObject

/** Only the official API refresh-cookie scope, never the SSO account domain. */
internal interface SessionCookieBridge {
    fun read(): String?
    fun write(cookies: List<String>)
}

internal object SessionRenewal {
    const val REFRESH_URL = "https://monev-api.maganghub.kemnaker.go.id/api/v1/auth/refresh"
    private val flight = Any()
    private var failed: Pair<Long, SessionVault.Credentials>? = null
    private var failedAt = 0L
    private val browser = object : SessionCookieBridge {
        override fun read(): String? = CookieManager.getInstance().getCookie(REFRESH_URL)
        override fun write(cookies: List<String>) {
            val manager = CookieManager.getInstance()
            cookies.forEach { manager.setCookie(REFRESH_URL, it) }
            manager.flush()
        }
    }

    /** Preflight happens off the UI thread, before repository snapshots capture credentials. */
    fun prepare(context: Context) {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Session renewal requires a background thread" }
        ensure(context.applicationContext, HttpsAttendanceTransport(), browser)
    }

    @JvmStatic fun ensure(context: Context, transport: AttendanceTransport, cookies: SessionCookieBridge): Boolean = synchronized(flight) renewal@ {
        val vault = SessionVault(context)
        val state = AppState(context)
        val version: Long
        val old: SessionVault.Credentials
        synchronized(SessionVault.SESSION_LOCK) {
            version = state.sessionVersion
            old = vault.credentials() ?: return@renewal false
        }
        if (!SessionTokenPolicy.needsRefresh(old.accessToken, System.currentTimeMillis() / 1000)) return@renewal true
        if (!vault.renewalEnabled()) return@renewal false
        val key = version to old
        if (failed == key && SystemClock.elapsedRealtime() - failedAt < 5000) return@renewal false
        fun current() = state.sessionVersion == version && vault.credentials() == old && vault.renewalEnabled()
        fun attempt(): Boolean { return try {
            val cookie = cookies.read()?.takeIf { it.isNotBlank() && CredentialPolicy.validCookie(it) }
                ?: return false
            if (!synchronized(SessionVault.SESSION_LOCK) { current() }) return false
            val refresh = transport.execute(AttendanceRequest("/auth/refresh", "POST", credentials = SessionVault.Credentials("", cookie)))
            if (refresh.status !in 200..299 || refresh.authenticationRequired || refresh.body.length > 1_048_576) return false
            val token = JSONObject(refresh.body).opt("access_token") as? String ?: return false
            if (!CredentialPolicy.validToken(token) || SessionTokenPolicy.needsRefresh(token, System.currentTimeMillis() / 1000)) return false
            if (!synchronized(SessionVault.SESSION_LOCK) { current() }) return false
            val pinned = vault.ownerId()
            if (pinned == null && !SessionTokenPolicy.sameIdentity(old.accessToken, token)) return false
            val profile = transport.execute(AttendanceRequest("/users/me", "GET", credentials = SessionVault.Credentials(token, "")))
            if (profile.status !in 200..299 || profile.authenticationRequired || profile.body.length > 1_048_576) return false
            val owner = verifiedOwner(profile.body) ?: return false
            if (pinned != null && pinned != owner) return false
            val rotatedCookies = refresh.setCookies
            if (rotatedCookies.size > 16 || rotatedCookies.any { it.length > 16_384 || it.any(Char::isISOControl) }) return false
            synchronized(SessionVault.SESSION_LOCK) {
                if (!current() || !vault.rotate(version, old, token, owner)) false else {
                    // Logout cannot overtake this guarded cookie write; no password/cookie is saved in the vault.
                    if (rotatedCookies.isNotEmpty()) cookies.write(rotatedCookies)
                    true
                }
            }
        } catch (_: Exception) { false } }
        val success = attempt()
        if (success) failed = null else { failed = key; failedAt = SystemClock.elapsedRealtime() }
        success
    }

    internal fun verifiedOwner(body: String): String? = try {
        val profile = JSONObject(body).getJSONObject("data")
        if (!(profile.opt("user_type") as? String).equals("peserta", ignoreCase = true)) null else {
            val raw = profile.opt("id")
            val id = when (raw) { is String -> raw; is Number -> raw.toString(); else -> "" }
            id.takeIf { it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) }
        }
    } catch (_: Exception) { null }
}

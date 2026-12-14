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
    // ponytail: one in-memory candidate; process death may require reopening the official session.
    private data class Candidate(val version: Long, val old: SessionVault.Credentials, val token: String, val cookies: List<String>)
    private var pending: Candidate? = null
    private val browser = object : SessionCookieBridge {
        override fun read(): String? = CookieManager.getInstance().getCookie(REFRESH_URL)
        override fun write(cookies: List<String>) {
            val manager = CookieManager.getInstance()
            cookies.forEach { manager.setCookie(REFRESH_URL, it) }
            manager.flush()
            val observed = manager.getCookie(REFRESH_URL).orEmpty().split(';').mapNotNull { part ->
                val pair = part.trim().split('=', limit = 2)
                if (pair.size == 2) pair[0] to pair[1] else null
            }.toMap()
            for (header in cookies) {
                val pair = header.substringBefore(';').split('=', limit = 2)
                check(pair.size == 2) { "Invalid official cookie" }
                val deleted = header.split(';').any { it.trim().equals("Max-Age=0", ignoreCase = true) } || pair[1].isEmpty()
                check(if (deleted) pair[0] !in observed else observed[pair[0]] == pair[1]) { "Official cookie was not persisted" }
            }
        }
    }

    /** Preflight happens off the UI thread, before repository snapshots capture credentials. */
    fun prepare(context: Context, margin: Long = SessionTokenPolicy.DEFAULT_MARGIN): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper() || Thread.holdsLock(SessionVault.SESSION_LOCK)) return false
        return ensure(context.applicationContext, HttpsAttendanceTransport(), browser, margin)
    }

    @JvmStatic fun ensure(context: Context, transport: AttendanceTransport, cookies: SessionCookieBridge): Boolean =
        ensure(context, transport, cookies, SessionTokenPolicy.DEFAULT_MARGIN)

    @JvmStatic fun ensure(
        context: Context, transport: AttendanceTransport, cookies: SessionCookieBridge, margin: Long
    ): Boolean = synchronized(flight) renewal@ {
        val vault = SessionVault(context)
        val state = AppState(context)
        val version: Long
        val old: SessionVault.Credentials
        synchronized(SessionVault.SESSION_LOCK) {
            version = state.sessionVersion
            old = vault.credentials() ?: return@renewal false
        }
        pending?.let { candidate ->
            if (!vault.renewalEnabled() || candidate.version != version ||
                (candidate.old != old && candidate.token != old.accessToken)) pending = null
            else if (candidate.token == old.accessToken) {
                // A token was committed but the platform cookie write failed; retry only that write.
                return@renewal try {
                    synchronized(SessionVault.SESSION_LOCK) {
                        if (!vault.matches(version) || !vault.renewalEnabled()) false else {
                            if (candidate.cookies.isNotEmpty()) cookies.write(candidate.cookies)
                            pending = null
                            true
                        }
                    }
                } catch (_: Exception) { false }
            }
        }
        if (!SessionTokenPolicy.needsRefresh(old.accessToken, System.currentTimeMillis() / 1000, margin)) return@renewal true
        val log = SessionFailureLog(context)
        if (!vault.renewalEnabled()) { log.record("renewal", SessionFailure.NO_CONSENT); return@renewal false }
        val key = version to old
        if (failed == key && SystemClock.elapsedRealtime() - failedAt < 5000) return@renewal false
        fun current() = state.sessionVersion == version && vault.credentials() == old && vault.renewalEnabled()
        fun fail(reason: SessionFailure, status: Int = 0): Boolean { log.record("renewal", reason, status); return false }
        fun attempt(): Boolean { return try {
            var candidate = pending
            if (candidate == null || SessionTokenPolicy.needsRefresh(candidate.token, System.currentTimeMillis() / 1000)) {
                val previous = candidate
                val browserCookie = cookies.read()?.takeIf { CredentialPolicy.validCookie(it) }.orEmpty()
                val cookie = if (previous == null) browserCookie else rotatedCookie(browserCookie, previous.cookies)
                if (cookie.isBlank() || !CredentialPolicy.validCookie(cookie)) return fail(SessionFailure.NO_COOKIE)
                if (!synchronized(SessionVault.SESSION_LOCK) { current() }) return false
                val refresh = transport.execute(AttendanceRequest("/auth/refresh", "POST", credentials = SessionVault.Credentials("", cookie)))
                if (refresh.status !in 200..299 || refresh.authenticationRequired || refresh.body.length > 1_048_576) return fail(SessionFailure.REFRESH_REJECTED, refresh.status)
                val token = JSONObject(refresh.body).opt("access_token") as? String ?: return fail(SessionFailure.TOKEN_INVALID)
                if (!CredentialPolicy.validToken(token) || SessionTokenPolicy.needsRefresh(token, System.currentTimeMillis() / 1000)) return fail(SessionFailure.TOKEN_INVALID)
                val rotated = (previous?.cookies.orEmpty() + refresh.setCookies).associateBy { header ->
                    val parsed = java.net.HttpCookie.parse(header).single()
                    listOf(parsed.name, parsed.domain?.lowercase().orEmpty(), parsed.path.orEmpty())
                }.values.toList()
                if (rotated.size > 16 || rotated.any { it.length > 16_384 || it.any(Char::isISOControl) }) return fail(SessionFailure.TOKEN_INVALID)
                candidate = Candidate(version, old, token, rotated)
                pending = candidate
            }
            val token = candidate.token
            if (!synchronized(SessionVault.SESSION_LOCK) { current() }) { pending = null; return false }
            val pinned = vault.ownerId()
            if (pinned == null && !SessionTokenPolicy.sameIdentity(old.accessToken, token)) { pending = null; return fail(SessionFailure.OWNER_MISMATCH) }
            val profile = transport.execute(AttendanceRequest("/users/me", "GET", credentials = SessionVault.Credentials(token, "")))
            if (profile.status !in 200..299 || profile.authenticationRequired || profile.body.length > 1_048_576) {
                if (profile.status in 400..499 && profile.status != 429) pending = null
                return fail(SessionFailure.PROFILE_REJECTED, profile.status)
            }
            val owner = verifiedOwner(profile.body) ?: run { pending = null; return fail(SessionFailure.OWNER_MISMATCH) }
            if ((pinned != null && pinned != owner) || (pinned == null && SessionTokenPolicy.subject(old.accessToken) != owner)) {
                pending = null; return fail(SessionFailure.OWNER_MISMATCH)
            }
            val rotatedCookies = candidate.cookies
            synchronized(SessionVault.SESSION_LOCK) {
                if (!current() || !vault.rotate(version, old, token, owner)) false else {
                    // Logout cannot overtake this guarded cookie write; no password/cookie is saved in the vault.
                    if (rotatedCookies.isNotEmpty()) {
                        try { cookies.write(rotatedCookies) } catch (error: Exception) { log.record("renewal", SessionFailure.COOKIE_WRITE_FAILED); throw error }
                    }
                    pending = null
                    true
                }
            }
        } catch (error: Exception) {
            if (error is java.io.IOException || error is javax.net.ssl.SSLException || error is AttendanceTransportException) log.record("renewal", SessionFailure.NETWORK)
            false
        } }
        val success = attempt()
        if (success) { failed = null; log.clear("renewal") } else { failed = key; failedAt = SystemClock.elapsedRealtime() }
        success
    }

    /** Reuse only API-scoped replacement cookies in memory until the owner is verified. */
    private fun rotatedCookie(original: String, replacements: List<String>): String {
        val uri = java.net.URI(REFRESH_URL)
        val jar = java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ORIGINAL_SERVER)
        for (part in original.split(';')) {
            val pair = part.trim().split('=', limit = 2)
            if (pair.size == 2) jar.put(uri, mapOf("Set-Cookie" to listOf("${pair[0]}=${pair[1]}; Path=/api/v1/auth/refresh; Secure")))
        }
        replacements.forEach { jar.put(uri, mapOf("Set-Cookie" to listOf(it))) }
        return jar.get(uri, emptyMap()).entries.filter { it.key.equals("Cookie", ignoreCase = true) }
            .flatMap { it.value }.joinToString("; ")
    }

    internal fun verifiedOwner(body: String): String? = try {
        val profile = JSONObject(body).getJSONObject("data")
        if (!(profile.opt("user_type") as? String).equals("peserta", ignoreCase = true)) null else {
            val raw = profile.opt("id")
            val id = when (raw) {
                is String -> raw
                is Number -> runCatching { raw.toString().toBigDecimal().toBigIntegerExact().toString() }.getOrDefault("")
                else -> ""
            }
            id.takeIf { it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) }
        }
    } catch (_: Exception) { null }
}

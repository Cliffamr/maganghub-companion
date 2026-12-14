package dev.kalane.maganghub

import org.json.JSONObject
import java.util.Base64

/** Unverified JWT claims only decide when to ask the official server; never authorize a request. */
internal object SessionTokenPolicy {
    private fun claims(token: String): JSONObject? = try {
        if (!CredentialPolicy.validToken(token)) null else token.split('.').takeIf { it.size == 3 }
            ?.get(1)?.let { JSONObject(String(Base64.getUrlDecoder().decode(it), Charsets.UTF_8)) }
    } catch (_: Exception) { null }

    /** Official client preflight: refresh when the token expires within a minute. */
    const val DEFAULT_MARGIN = 60L

    @JvmStatic fun needsRefresh(token: String, now: Long): Boolean = needsRefresh(token, now, DEFAULT_MARGIN)

    /** A wider [margin] only makes background renewal earlier; opaque tokens without exp are never guessed. */
    @JvmStatic fun needsRefresh(token: String, now: Long, margin: Long): Boolean {
        val value = claims(token)?.opt("exp")
        val expiry = when (value) { is Long -> value; is Int -> value.toLong(); else -> return false }
        return expiry >= 0 && now >= 0 && margin >= 0 && expiry <= if (now > Long.MAX_VALUE - margin) Long.MAX_VALUE else now + margin
    }

    fun subject(token: String): String? = identityClaim(claims(token), "sub")
    private fun identityClaim(claims: JSONObject?, key: String): String? = (claims?.opt(key) as? String)
        ?.takeIf { it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) }

    @JvmStatic fun sameIdentity(first: String, second: String): Boolean {
        val a = claims(first); val b = claims(second)
        val issuer = identityClaim(a, "iss") ?: return false
        val subject = identityClaim(a, "sub") ?: return false
        return issuer == identityClaim(b, "iss") && subject == identityClaim(b, "sub")
    }
}

package dev.kalane.maganghub

import android.content.Context
import java.security.MessageDigest

/** Why the local session is unavailable or could not be renewed. Codes only: never a token, cookie, body or account id. */
internal enum class SessionFailure(val label: String) {
    KEY_MISSING("kunci enkripsi perangkat tidak tersedia"),
    DECRYPT_FAILED("data sesi tersimpan tidak dapat dibuka"),
    INVALID_PAYLOAD("isi sesi tersimpan tidak valid"),
    USER_DISCONNECT("sesi diputus dari aplikasi"),
    NO_CONSENT("pembaruan token belum diizinkan"),
    TOKEN_REJECTED("server menolak token tersimpan; pembaruan dicoba"),
    NO_COOKIE("cookie API resmi tidak ditemukan di WebView"),
    REFRESH_REJECTED("server menolak pembaruan token"),
    PROFILE_REJECTED("server menolak verifikasi profil"),
    TOKEN_INVALID("token baru dari server tidak valid"),
    OWNER_MISMATCH("akun token baru tidak cocok"),
    COOKIE_WRITE_FAILED("cookie pengganti gagal ditulis ke WebView"),
    NETWORK("jaringan atau respons tidak terduga")
}

internal object SessionFailurePolicy {
    /** Same cause is not rewritten more than once an hour, so frequent reads never churn storage. */
    const val REPEAT_MS = 60L * 60L * 1000L

    fun shouldRecord(lastCode: String?, lastAt: Long, code: String, now: Long): Boolean =
        lastCode != code || lastAt <= 0L || now < lastAt || now - lastAt >= REPEAT_MS

    fun parse(code: String?): SessionFailure? = SessionFailure.values().firstOrNull { it.name == code }

    fun describe(failure: SessionFailure, httpStatus: Int, at: Long, now: Long): String {
        val status = if (httpStatus in 100..599) " (HTTP $httpStatus)" else ""
        val age = if (at <= 0L || now < at) "" else when (val minutes = (now - at) / 60_000) {
            0L -> ", baru saja"
            in 1L..59L -> ", $minutes menit lalu"
            else -> ", ${minutes / 60} jam lalu"
        }
        return failure.label + status + age
    }

    /** Stable, non-reversible tag so the app can tell "same account" without keeping the account id. */
    fun ownerTag(owner: String): String =
        MessageDigest.getInstance("SHA-256").digest(("maganghub.owner.v1:" + owner).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(32)
}

internal class SessionFailureLog(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("maganghub_session_failure", Context.MODE_PRIVATE)

    /** [slot] is "session" (vault unreadable) or "renewal" (token refresh failed). */
    fun record(slot: String, failure: SessionFailure, httpStatus: Int = 0) {
        try {
            val now = System.currentTimeMillis()
            if (!SessionFailurePolicy.shouldRecord(prefs.getString("$slot.code", null), prefs.getLong("$slot.at", 0L), failure.name, now) &&
                prefs.getInt("$slot.http", 0) == httpStatus) return
            prefs.edit().putString("$slot.code", failure.name).putLong("$slot.at", now).putInt("$slot.http", httpStatus).apply()
        } catch (_: Exception) { /* Diagnostics must never break the session path. */ }
    }

    fun clear(slot: String) {
        try {
            if (prefs.contains("$slot.code")) prefs.edit().remove("$slot.code").remove("$slot.at").remove("$slot.http").apply()
        } catch (_: Exception) { }
    }

    fun last(slot: String): String? = try {
        SessionFailurePolicy.parse(prefs.getString("$slot.code", null))?.let {
            SessionFailurePolicy.describe(it, prefs.getInt("$slot.http", 0), prefs.getLong("$slot.at", 0L), System.currentTimeMillis())
        }
    } catch (_: Exception) { null }

    fun lastCode(slot: String): String? = try { prefs.getString("$slot.code", null) } catch (_: Exception) { null }
}

/** One-time consent marker kept outside the vault so it survives a lost vault; holds no token, cookie or account id. */
internal class SessionRestoreConsent(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("maganghub_session_restore", Context.MODE_PRIVATE)

    fun granted(): Boolean = try { prefs.getBoolean("granted", false) && prefs.getString("owner", null) != null } catch (_: Exception) { false }
    fun ownerTag(): String? = try { prefs.getString("owner", null) } catch (_: Exception) { null }
    fun grant(owner: String) {
        prefs.edit().putBoolean("granted", true).putString("owner", SessionFailurePolicy.ownerTag(owner)).commit()
    }
    fun revoke() { try { prefs.edit().clear().commit() } catch (_: Exception) { } }
}

/** Pure decisions so they can be tested without WebView or Keystore. */
internal object SessionRestorePolicy {
    enum class SessionState { ABSENT, EXPIRED, HEALTHY }

    fun stateOf(hasSession: Boolean, tokenExpired: Boolean): SessionState =
        if (!hasSession) SessionState.ABSENT else if (tokenExpired) SessionState.EXPIRED else SessionState.HEALTHY

    /** Silent restore is attempted only on the official dashboard, after consent, and only when the stored session is not healthy. */
    fun shouldAttempt(consentGranted: Boolean, onDashboard: Boolean, state: SessionState, alreadyDone: Boolean): Boolean =
        consentGranted && onDashboard && !alreadyDone && state != SessionState.HEALTHY

    /** The verified account must be the one that gave consent; any other account needs the explicit dialog. */
    fun acceptOwner(consentGranted: Boolean, consentOwnerTag: String?, verifiedOwner: String): Boolean =
        consentGranted && consentOwnerTag != null && consentOwnerTag == SessionFailurePolicy.ownerTag(verifiedOwner)
}

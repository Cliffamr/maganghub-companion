package dev.kalane.maganghub

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SessionVault(context: Context, accessToken: String? = null, refreshCookie: String? = null) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        if (accessToken != null && refreshCookie != null) save(accessToken, refreshCookie)
    }

    /** Validates the encrypted record instead of treating partial preferences as a session. */
    fun hasSession(): Boolean = synchronized(SESSION_LOCK) { credentialsLocked() != null }

    fun save(token: String, cookie: String) = synchronized(SESSION_LOCK) {
        if (!CredentialPolicy.validToken(token) || !CredentialPolicy.validCookie(cookie)) {
            clearLocked()
            return@synchronized
        }
        val previous = credentialsLocked()
        val replacing = previous != null && previous != Credentials(token, cookie)
        persistLocked(token, cookie, if (replacing) null else payloadLocked()?.opt("owner") as? String,
            !replacing && payloadLocked()?.opt("renewal") == true)
        if (replacing) {
            AppState(app).bumpSessionVersion()
            AppState(app).clearStatus()
            ReviewNotificationStore(app).clear()
            ReviewNotifications(app).cancelAll()
        }
    }

    /** The caller has explicit consent and has verified /users/me for this token. */
    internal fun saveVerified(token: String, owner: String) = synchronized(SESSION_LOCK) {
        require(CredentialPolicy.validToken(token) && validOwner(owner))
        val replacing = credentialsLocked()?.let { it != Credentials(token, "") } == true
        persistLocked(token, "", owner, true)
        if (replacing) {
            AppState(app).bumpSessionVersion()
            AppState(app).clearStatus()
            ReviewNotificationStore(app).clear()
            ReviewNotifications(app).cancelAll()
        }
    }

    internal fun ownerId(): String? = synchronized(SESSION_LOCK) { payloadLocked()?.opt("owner") as? String }
    internal fun matches(version: Long): Boolean = synchronized(SESSION_LOCK) {
        AppState(app).sessionVersion == version && credentialsLocked() != null
    }
    /** Accept verified rotation within the captured account boundary; retain equality for disconnected local views. */
    internal fun matches(version: Long, expected: Credentials?): Boolean = synchronized(SESSION_LOCK) {
        val current = credentialsLocked()
        AppState(app).sessionVersion == version && (current == expected || (current != null && expected != null))
    }
    internal fun renewalEnabled(): Boolean = synchronized(SESSION_LOCK) { payloadLocked()?.opt("renewal") == true }
    internal fun allowRenewal(version: Long, expected: Credentials): Boolean = synchronized(SESSION_LOCK) {
        if (AppState(app).sessionVersion != version || credentialsLocked() != expected) return@synchronized false
        persistLocked(expected.accessToken, expected.refreshCookie, ownerId(), true); true
    }
    internal fun blockRenewal(version: Long) = synchronized(SESSION_LOCK) {
        if (AppState(app).sessionVersion == version) credentialsLocked()?.let {
            persistLocked(it.accessToken, it.refreshCookie, ownerId(), false)
        }
    }
    internal fun bindOwner(version: Long, expected: Credentials, owner: String): Boolean = synchronized(SESSION_LOCK) {
        if (!validOwner(owner) || !matches(version) || (credentialsLocked() != expected && ownerId() != owner) ||
            (ownerId() != null && ownerId() != owner)) return@synchronized false
        if (ownerId() == null) persistLocked(expected.accessToken, expected.refreshCookie, owner, renewalEnabled())
        true
    }
    /** Same-owner CAS rotation never advances account generation or clears dated approval. */
    internal fun rotate(version: Long, expected: Credentials, token: String, owner: String): Boolean = synchronized(SESSION_LOCK) {
        if (!renewalEnabled() || !CredentialPolicy.validToken(token) || !validOwner(owner) ||
            AppState(app).sessionVersion != version || credentialsLocked() != expected ||
            (ownerId() != null && ownerId() != owner) ||
            (ownerId() == null && !SessionTokenPolicy.sameIdentity(expected.accessToken, token))) return@synchronized false
        persistLocked(token, "", owner, true); true
    }
    private fun validOwner(owner: String) = owner.isNotBlank() && owner.length <= 256 && owner.none(Char::isISOControl)
    private fun persistLocked(token: String, cookie: String, owner: String?, renewal: Boolean) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(AAD.toByteArray(StandardCharsets.UTF_8))
        val payload = JSONObject().put("accessToken", token).put("refreshCookie", cookie)
            .put("owner", owner ?: JSONObject.NULL).put("renewal", renewal)
            .toString().toByteArray(StandardCharsets.UTF_8)
        val encrypted = cipher.doFinal(payload)
        check(encrypted.size <= MAX_BLOB) { "Session payload too large" }
        val committed = prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
        if (!committed) throw IllegalStateException("Unable to persist session")
        SessionFailureLog(app).clear("session")
    }

    fun clear() = synchronized(SESSION_LOCK) { clearLocked() }

    internal fun credentials(): Credentials? = synchronized(SESSION_LOCK) { credentialsLocked() }

    private fun clearLocked() {
        prefs.edit().remove(KEY_CIPHERTEXT).remove(KEY_IV).commit()
    }

    private fun credentialsLocked(): Credentials? = payloadLocked()?.let {
        Credentials(it.getString("accessToken"), it.getString("refreshCookie"))
    }
    private fun payloadLocked(): JSONObject? {
        val encoded = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
        val encodedIv = prefs.getString(KEY_IV, null) ?: return null
        fun unreadable(reason: SessionFailure): JSONObject? { SessionFailureLog(app).record("session", reason); return null }
        return try {
            if (encoded.length > MAX_BLOB || encodedIv.length > MAX_BLOB) return unreadable(SessionFailure.INVALID_PAYLOAD)
            val encrypted = Base64.decode(encoded, Base64.DEFAULT)
            val iv = Base64.decode(encodedIv, Base64.DEFAULT)
            if (iv.size != 12 || encrypted.isEmpty() || encrypted.size > MAX_BLOB) return unreadable(SessionFailure.INVALID_PAYLOAD)
            // Reading must never create a key: a transient Keystore miss would otherwise orphan the stored session.
            val key = existingKey() ?: return unreadable(SessionFailure.KEY_MISSING)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            cipher.updateAAD(AAD.toByteArray(StandardCharsets.UTF_8))
            val payload = JSONObject(String(cipher.doFinal(encrypted), StandardCharsets.UTF_8))
            val token = payload.optString("accessToken", "")
            val cookie = payload.optString("refreshCookie", "")
            if (!CredentialPolicy.validToken(token) || !CredentialPolicy.validCookie(cookie)) unreadable(SessionFailure.INVALID_PAYLOAD)
            else payload
        } catch (_: Exception) {
            unreadable(SessionFailure.DECRYPT_FAILED)
        }
    }

    /** Read-only lookup. Null means "not available right now", never "create a new one". */
    private fun existingKey(): SecretKey? = try {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.getKey(KEY_ALIAS, null) as? SecretKey
    } catch (_: Exception) { null }

    /** Persisting replaces the whole record, so a missing key may be created here and only here. */
    private fun key(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(false)
                .build()
        )
        return generator.generateKey()
    }

    internal data class Credentials(val accessToken: String, val refreshCookie: String)

    internal companion object {
        /** One process-wide lock for credentials, session generations, and their state commits. */
        val SESSION_LOCK = Any()

        private const val PREFS = "maganghub_session_vault"
        private const val KEY_ALIAS = "maganghub_session_aes"
        private const val KEY_CIPHERTEXT = "ciphertext"
        private const val KEY_IV = "iv"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val AAD = "maganghub.session.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MAX_BLOB = 131_072
    }
}

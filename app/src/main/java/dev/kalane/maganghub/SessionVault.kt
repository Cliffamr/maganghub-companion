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
        if (replacing) {
            AppState(app).bumpSessionVersion()
            AppState(app).clearStatus()
            ReviewNotificationStore(app).clear()
            ReviewNotifications(app).cancelAll()
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(AAD.toByteArray(StandardCharsets.UTF_8))
        val payload = JSONObject().put("accessToken", token).put("refreshCookie", cookie)
            .toString().toByteArray(StandardCharsets.UTF_8)
        val encrypted = cipher.doFinal(payload)
        check(encrypted.size <= MAX_BLOB) { "Session payload too large" }
        val committed = prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
        if (!committed) throw IllegalStateException("Unable to persist session")
    }

    fun clear() = synchronized(SESSION_LOCK) { clearLocked() }

    internal fun credentials(): Credentials? = synchronized(SESSION_LOCK) { credentialsLocked() }

    private fun clearLocked() {
        prefs.edit().remove(KEY_CIPHERTEXT).remove(KEY_IV).commit()
    }

    private fun credentialsLocked(): Credentials? {
        return try {
            val encoded = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
            val encodedIv = prefs.getString(KEY_IV, null) ?: return null
            if (encoded.length > MAX_BLOB || encodedIv.length > MAX_BLOB) return null
            val encrypted = Base64.decode(encoded, Base64.DEFAULT)
            val iv = Base64.decode(encodedIv, Base64.DEFAULT)
            if (iv.size != 12 || encrypted.isEmpty() || encrypted.size > MAX_BLOB) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            cipher.updateAAD(AAD.toByteArray(StandardCharsets.UTF_8))
            val payload = JSONObject(String(cipher.doFinal(encrypted), StandardCharsets.UTF_8))
            val token = payload.optString("accessToken", "")
            val cookie = payload.optString("refreshCookie", "")
            if (!CredentialPolicy.validToken(token) || !CredentialPolicy.validCookie(cookie)) null
            else Credentials(token, cookie)
        } catch (_: Exception) {
            null
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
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

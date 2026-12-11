package dev.kalane.maganghub

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.time.LocalDate
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Text only. Call disk/keystore operations on IO, never the UI thread. Errors preserve ciphertext. */
class AttendanceDraftStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("attendance_drafts_v1", Context.MODE_PRIVATE)
    private val epoch = generation

    fun load(owner: String, date: String): AttendanceInput? = synchronized(LOCK) {
        if (epoch != generation) return@synchronized null
        val id = id(owner, date)
        prefs.getString(id, null)?.let { decode(id, it) }
    }

    internal fun save(owner: String, date: String, input: AttendanceInput, revision: Long) = synchronized(LOCK) {
        if (epoch != generation || revision < (latest[id(owner, date)] ?: 0L)) return@synchronized false
        validate(input)
        val id = id(owner, date)
        // Authenticate every retained record before replacing/evicting anything: key loss is not an empty store.
        prefs.all.forEach { (key, value) -> decode(key, value as String) }
        val payload = JSONObject().put("status", input.status).put("activity", input.activity)
            .put("lesson", input.lesson).put("obstacles", input.obstacles).put("leave", input.leaveReason)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
        val record = JSONObject().put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(cipher.doFinal(payload.toString().toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
            .put("updated", System.currentTimeMillis()).toString()
        val editor = prefs.edit().putString(id, record)
        val others = prefs.all.filterKeys { it != id }.entries.sortedBy { JSONObject(it.value as String).getLong("updated") }
        others.take((others.size - 19).coerceAtLeast(0)).forEach { editor.remove(it.key) }
        check(editor.commit()) { "Draft tidak dapat disimpan." }
        latest.merge(id, revision) { old, new -> maxOf(old, new) }
        true
    }

    internal fun remove(owner: String, date: String) = synchronized(LOCK) {
        if (epoch == generation) {
            val id = id(owner, date)
            latest[id] = sequence.incrementAndGet()
            check(prefs.edit().remove(id).commit()) { "Draft tidak dapat dihapus." }
        }
    }

    /** Explicit logout cleanup. Invalidates previously queued writers, including other Activity instances. */
    fun clear() = synchronized(LOCK) {
        generation++
        latest.clear()
        check(prefs.edit().clear().commit()) { "Draft tidak dapat dihapus." }
    }

    internal fun revision(owner: String, date: String): Long {
        val value = sequence.incrementAndGet()
        latest[id(owner, date)] = value
        return value
    }

    private fun decode(id: String, raw: String): AttendanceInput {
        require(raw.length <= 180_000) { "Draft rusak." }
        val record = JSONObject(raw)
        val iv = Base64.decode(record.getString("iv"), Base64.NO_WRAP)
        require(iv.size == 12) { "Draft rusak." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, iv))
        cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
        val data = JSONObject(String(cipher.doFinal(Base64.decode(record.getString("data"), Base64.NO_WRAP)), Charsets.UTF_8))
        return AttendanceInput(data.getString("status"), data.getString("activity"), data.getString("lesson"),
            data.getString("obstacles"), data.getString("leave"), false).also { validate(it) }
    }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create && prefs.all.isEmpty()) { "Kunci draft tidak tersedia; data terenkripsi dipertahankan." }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun validate(input: AttendanceInput) {
        require(input.status in setOf("PRESENT", "ON_LEAVE", "ABSENT"))
        require(listOf(input.activity, input.lesson, input.obstacles, input.leaveReason).all { it.length <= 5_000 })
    }

    private fun id(owner: String, date: String): String {
        require(owner.isNotBlank() && owner.length <= 512)
        require(LocalDate.parse(date).toString() == date)
        return MessageDigest.getInstance("SHA-256").digest("attendance.v1\u0000$owner\u0000$date".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    companion object {
        // ponytail: one process-wide IO queue; per-owner queues only if profiling warrants it.
        internal val IO = Executors.newSingleThreadExecutor()
        private val LOCK = Any()
        private const val ALIAS = "maganghub_attendance_drafts_aes_v1"
        @Volatile private var generation = 0L
        private val sequence = java.util.concurrent.atomic.AtomicLong()
        private val latest = java.util.concurrent.ConcurrentHashMap<String, Long>()
    }
}

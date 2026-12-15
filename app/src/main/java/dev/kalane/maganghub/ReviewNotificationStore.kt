package dev.kalane.maganghub

import android.content.Context
import java.security.MessageDigest
import org.json.JSONObject

/** Only namespace/ID hashes, presentation keys, and announcement fingerprints reach disk. */
class ReviewNotificationStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun apply(
        accountId: String,
        version: Long,
        current: Map<String, String>,
        deliver: (String) -> Boolean
    ): List<String> = synchronized(SessionVault.SESSION_LOCK) {
        if (!sessionIsCurrent(version)) return@synchronized emptyList()
        if (accountId.isBlank() || accountId.length > MAX_ACCOUNT || current.size > MAX_ENTRIES) {
            return@synchronized emptyList()
        }
        val epoch = stateEpoch
        val namespace = hash("$version:$accountId")
        val previous = read(namespace)
        val ids = linkedMapOf<String, String>()
        val snapshot = linkedMapOf<String, String>()
        for ((id, status) in current) {
            if (id.isBlank() || id.length > MAX_ID) continue
            val key = hash("$namespace:$id")
            val safe = safeStatus(status)
            if (safe == null) {
                previous?.get(key)?.let { snapshot[key] = it }
                continue
            }
            ids[key] = id
            snapshot[key] = safe
        }
        val next = snapshot.toMutableMap()
        val delivered = mutableListOf<String>()
        for (key in ReviewNotificationPolicy.events(previous, snapshot)) {
            if (!sessionIsCurrent(version) || stateEpoch != epoch) return@synchronized emptyList()
            val id = ids.getValue(key)
            val sent = try { deliver(id) } catch (_: Exception) { false }
            if (!sessionIsCurrent(version) || stateEpoch != epoch) return@synchronized emptyList()
            if (sent) {
                delivered.add(id)
            } else {
                // Keep this ID at its last delivered status; other IDs may still advance.
                val old = previous?.get(key)
                if (old == null) next.remove(key) else next[key] = old
            }
        }
        if (!sessionIsCurrent(version) || stateEpoch != epoch) return@synchronized emptyList()
        val values = JSONObject()
        for ((key, status) in next) values.put(key, status)
        val encoded = JSONObject().put("namespace", namespace).put("previous", values).toString()
        check(encoded.length <= MAX_JSON) { "Status notifikasi terlalu besar" }
        check(prefs.edit().clear().putString(KEY_STATE, encoded).commit()) {
            "Tidak dapat menyimpan status notifikasi"
        }
        stateEpoch++
        delivered
    }

    fun clear() = synchronized(SessionVault.SESSION_LOCK) { clearLocked() }

    private fun sessionIsCurrent(version: Long): Boolean {
        if (!SessionVault(app).hasSession()) {
            clearLocked()
            return false
        }
        return AppState(app).sessionVersion == version
    }

    private fun clearLocked() {
        stateEpoch++ // Also invalidate an in-flight callback that clears/replaces state reentrantly.
        check(prefs.edit().clear().commit()) { "Tidak dapat menghapus status notifikasi" }
    }

    private fun read(namespace: String): Map<String, String>? = try {
        val raw = prefs.getString(KEY_STATE, null)
        if (raw == null || raw.length > MAX_JSON || raw.count { it == '{' } != 2 ||
            raw.any { it == '[' || it == ']' || it == '\\' }) {
            null
        } else {
            // Our format has exactly two flat objects, no arrays or escaped strings.
            // Reject nested/unbounded containers before JSONObject recursively parses them.
            val root = JSONObject(raw)
            val values = root.opt("previous") as? JSONObject
            if (root.length() != 2 || root.opt("namespace") != namespace ||
                values == null || values.length() > MAX_ENTRIES) {
                null
            } else {
                val result = linkedMapOf<String, String>()
                var valid = true
                for (key in values.keys()) {
                    val status = values.opt(key) as? String
                    if (!HASH.matches(key) || status == null ||
                        (status !in STATUSES && !ANNOUNCEMENT_HASH.matches(status) && !CHANGE_HASH.matches(status))) {
                        valid = false
                        break
                    }
                    result[key] = status
                }
                if (valid) result else null
            }
        }
    } catch (_: Exception) {
        null // Malformed/legacy state becomes a silent baseline, never a batch of alerts.
    }

    private fun safeStatus(status: String): String? = when {
        status in STATUSES -> status
        status.startsWith("announcement:") && status.length in 14..MAX_FINGERPRINT ->
            "announcement:${hash(status)}"
        status.startsWith("change:") && status.length in 8..MAX_FINGERPRINT -> "change:${hash(status)}"
        else -> null
    }

    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private companion object {
        var stateEpoch = 0L // Accessed only under SESSION_LOCK, across store instances.
        const val PREFS = "maganghub_review_notification_state"
        const val KEY_STATE = "state"
        const val MAX_ENTRIES = 1_000
        const val MAX_JSON = 262_144
        const val MAX_ACCOUNT = 256
        const val MAX_ID = 512
        const val MAX_FINGERPRINT = 128
        val HASH = Regex("[0-9a-f]{64}")
        val ANNOUNCEMENT_HASH = Regex("announcement:[0-9a-f]{64}")
        val CHANGE_HASH = Regex("change:[0-9a-f]{64}")
        val STATUSES = setOf("approved", "approvedLeave", "revision", "rejected", "pending",
            "revisionSubmitted", "empty", "holiday", "absent")
    }
}

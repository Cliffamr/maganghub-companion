package dev.kalane.maganghub

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

data class ReportDraft(val activity: String, val lesson: String, val obstacles: String)

/** The user's own Gemini API key, encrypted with an AndroidKeyStore key; never logged or backed up. */
class GeminiKeyStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasKey(): Boolean = key() != null

    fun save(value: String) {
        val trimmed = value.trim()
        require(GeminiDraft.validKey(trimmed)) { "Format kunci API tidak dikenali." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secret())
        val encrypted = cipher.doFinal(trimmed.toByteArray(StandardCharsets.UTF_8))
        check(prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()) { "Kunci API tidak tersimpan." }
    }

    fun key(): String? = try {
        val encrypted = Base64.decode(prefs.getString(KEY_CIPHERTEXT, null) ?: return null, Base64.DEFAULT)
        val iv = Base64.decode(prefs.getString(KEY_IV, null) ?: return null, Base64.DEFAULT)
        val stored = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, stored, GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), StandardCharsets.UTF_8).takeIf(GeminiDraft::validKey)
    } catch (_: Exception) { null }

    fun clear() { prefs.edit().clear().commit() }

    private fun secret(): SecretKey {
        (KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }

    private companion object {
        const val PREFS = "maganghub_gemini_key"
        const val ALIAS = "maganghub_gemini_aes"
        const val KEY_CIPHERTEXT = "ciphertext"
        const val KEY_IV = "iv"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}

/** Direct call from the phone to Google Gemini with the user's key; the result only fills the form, never sends. */
object GeminiDraft {
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent"
    const val MIN_TEXT = 100

    fun validKey(value: String): Boolean = value.length in 20..200 && value.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    fun prompt(date: String, points: String, current: ReportDraft?): String = buildString {
        append("Kamu membantu peserta magang menulis laporan harian MagangHub tanggal $date dalam Bahasa Indonesia yang baku, sopan, dan jujur. ")
        append("Tulis tiga bagian: activity (uraian aktivitas), lesson (pembelajaran yang diperoleh), obstacles (kendala yang dialami dan cara mengatasinya). ")
        append("Setiap bagian 150-600 karakter, kalimat utuh tanpa poin, tanpa judul, tanpa markdown. ")
        append("Gunakan hanya fakta dari poin pengguna; jangan mengarang nama orang, angka, atau kegiatan baru. ")
        append("Jika poin tidak menyebut kendala, tulis bahwa tidak ada kendala berarti secara wajar.\n\n")
        append("Poin dari pengguna:\n").append(points.trim().take(4_000))
        if (current != null && listOf(current.activity, current.lesson, current.obstacles).any { it.isNotBlank() }) {
            append("\n\nDraf saat ini (perbaiki sesuai poin di atas):\n")
            append(JSONObject().put("activity", current.activity.take(4_000)).put("lesson", current.lesson.take(4_000)).put("obstacles", current.obstacles.take(4_000)))
        }
    }

    fun requestBody(prompt: String): String {
        val text = JSONObject().put("type", "STRING")
        val schema = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject().put("activity", text).put("lesson", text).put("obstacles", text))
            .put("required", JSONArray(listOf("activity", "lesson", "obstacles")))
        return JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("responseSchema", schema))
            .toString()
    }

    /** Null for any shape other than one candidate holding the three non-blank fields. */
    fun parse(body: String): ReportDraft? = try {
        val parts = JSONObject(body).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        val text = (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }
        val json = JSONObject(text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```"))
        fun field(name: String) = (json.opt(name) as? String)?.trim()?.take(4_000).orEmpty()
        ReportDraft(field("activity"), field("lesson"), field("obstacles"))
            .takeIf { listOf(it.activity, it.lesson, it.obstacles).none(String::isBlank) }
    } catch (_: Exception) { null }

    fun generate(key: String, date: String, points: String, current: ReportDraft?): ReportDraft {
        val connection = URL(ENDPOINT).openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("x-goog-api-key", key)
            connection.outputStream.use { it.write(requestBody(prompt(date, points, current)).toByteArray(StandardCharsets.UTF_8)) }
            val status = connection.responseCode
            if (status != 200) throw AttendanceRepositoryException(when (status) {
                400, 401, 403 -> "Kunci API Gemini ditolak. Periksa atau ganti kunci."
                429 -> "Kuota Gemini habis untuk saat ini. Coba lagi nanti."
                else -> "Gemini belum dapat membuat draf (HTTP $status). Coba lagi."
            })
            val body = connection.inputStream.reader(StandardCharsets.UTF_8).use { reader ->
                val output = StringBuilder()
                val buffer = CharArray(4096)
                while (output.length <= 1_048_576) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    output.append(buffer, 0, count)
                }
                if (output.length > 1_048_576) throw AttendanceRepositoryException("Jawaban Gemini terlalu besar.")
                output.toString()
            }
            return parse(body) ?: throw AttendanceRepositoryException("Jawaban Gemini tidak berisi tiga bagian laporan. Coba lagi.")
        } finally {
            connection.disconnect()
        }
    }
}

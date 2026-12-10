package dev.kalane.maganghub

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal data class ResignationLetter(val name: String, val mime: String, val size: Long, val open: () -> InputStream)

/** Own-only resignation flow. No cancellation or mentor/operator mutations. */
class ResignationRepository private constructor(
    private val context: Context?,
    private val transport: AttendanceTransport,
    private val upload: (ResignationLetter, SessionVault.Credentials?) -> AttendanceResponse
) {
    constructor(context: Context) : this(context.applicationContext, HttpsAttendanceTransport(), ::uploadLetter)
    internal constructor(transport: AttendanceTransport, upload: (ResignationLetter, SessionVault.Credentials?) -> AttendanceResponse) : this(null, transport, upload)
    private var testPending: JSONObject? = null

    fun load(): JSONObject {
        val api = ParticipantApi(context, transport)
        val profile = api.profile
        val current = normalize(api.read("/resignations/current"))
        current?.let { row ->
            if (row.has("participant_id") && row.opt("participant_id") != api.participantId) api.invalid()
            if (row.opt("id") !is String || row.getString("id").isBlank() || row.opt("status") !is String) api.invalid()
        }
        val result = JSONObject().put("profile", profile).put("current", current ?: JSONObject.NULL)
            .put("session_version", api.sessionVersion).put("today", "").put("minimum_date", "")
        try {
            val received: Long
            val raw = api.read("/system/time")
            received = elapsed()
            val converted = PlacementTimePolicy.convert(raw.toString(), profile) ?: api.invalid()
            val home = api.read("/users/me/home").opt("data") as? JSONObject ?: api.invalid()
            val clock = ServerClockPolicy.resolve(converted, received, elapsed(), true) ?: api.invalid()
            val today = clock.getString("today")
            result.put("today", today).put("home", home).put("minimum_date", ResignationPolicy.minimumDate(home, today))
        } catch (_: Exception) {
            result.put("block_reason", "Waktu server atau kehadiran belum dapat diverifikasi. Status tetap baca-saja; muat ulang sebelum mengajukan.")
        }
        api.guard()
        synchronized(MUTATION_LOCK) {
            pending(api.participantId)?.let { marker ->
                if (matches(current, marker)) clearPending(api.participantId)
                else result.put("uncertain", true)
            }
        }
        return result
    }

    @JvmName("submit")
    internal fun submit(expected: JSONObject, input: JSONObject, letter: ResignationLetter, confirmed: Boolean): JSONObject = synchronized(MUTATION_LOCK) {
        val early = ResignationPolicy.errors(expected, input, confirmed)
        if (early.isNotEmpty()) return@synchronized outcome(false, false, early.joinToString("\n"))
        var dispatched = false
        var createDispatched = false
        var owner = ""
        var marker: JSONObject? = null
        try {
            val api = ParticipantApi(context, transport)
            owner = api.participantId
            if (api.sessionVersion != expected.optLong("session_version", -1) || owner != expected.getJSONObject("profile").optString("id")) {
                return@synchronized outcome(false, false, "Sesi berubah; muat ulang sebelum mengirim.")
            }
            if (pending(owner) != null) return@synchronized outcome(false, true, UNCERTAIN)
            val fresh = load()
            val errors = ResignationPolicy.errors(fresh, input, confirmed)
            if (errors.isNotEmpty()) return@synchronized outcome(false, false, errors.joinToString("\n"), fresh)
            require(letter.mime == input.optString("mime") && letter.size == input.optLong("size") && letter.mime in ResignationPolicy.mimeTypes && letter.size in 1..ResignationPolicy.MAX_LETTER_BYTES)
            // Validate stream before marking dispatch; an unreadable/changed document cannot create a resignation.
            letter.open().use { stream -> validateHeader(stream, letter.mime) }
            val body = JSONObject().put("category", input.getString("category")).put("reason", input.getString("reason").trim())
                .put("effective_date", input.getString("effective_date"))
            marker = JSONObject().put("fingerprint", fingerprint(body)).put("previous_id", fresh.optJSONObject("current")?.optString("id").orEmpty())
            val uploadResponse = synchronized(SessionVault.SESSION_LOCK) {
                api.guard()
                if (!savePending(owner, marker!!)) error("Pengaman pengiriman tidak dapat disimpan.")
                dispatched = true
                upload(letter, context?.let { SessionVault(it).credentials() })
            }
            api.guard()
            if (uploadResponse.status !in 200..299 || uploadResponse.authenticationRequired) {
                if (uploadResponse.status in 400..499) { clearPending(owner); dispatched = false }
                return@synchronized outcome(false, dispatched, if (dispatched) UNCERTAIN else "Unggah surat ditolak (${uploadResponse.status}); pengajuan belum dikirim.")
            }
            require(uploadResponse.body.length <= 1_048_576)
            val fileId = JSONObject(uploadResponse.body).getJSONObject("data").opt("id") as? String ?: error("ID surat tidak valid.")
            require(fileId.isNotBlank() && fileId.length <= 256)
            body.put("letter_file_id", fileId)
            marker!!.put("file_id", fileId)
            // Upload can cross midnight or another attendance write. Re-read before the irreversible create.
            val afterUpload = load().apply { remove("uncertain") }
            api.guard()
            require(afterUpload.getJSONObject("profile").optString("id") == owner && afterUpload.optLong("session_version", -1) == api.sessionVersion)
            val changed = ResignationPolicy.errors(afterUpload, input, confirmed)
            if (changed.isNotEmpty()) {
                clearPending(owner)
                return@synchronized outcome(false, false, "Surat terunggah, pengajuan belum dibuat. ${changed.joinToString("\n")}", afterUpload)
            }
            val response = synchronized(SessionVault.SESSION_LOCK) {
                api.guard()
                check(savePending(owner, marker!!))
                createDispatched = true
                transport.execute(AttendanceRequest("/resignations", "POST", body = body, credentials = context?.let { SessionVault(it).credentials() }))
            }
            api.guard()
            if (response.status in 400..499 && response.status != 409 && !response.authenticationRequired) {
                clearPending(owner)
                return@synchronized outcome(false, false, "Pengajuan ditolak (${response.status}). Muat ulang sebelum mencoba lagi.")
            }
        } catch (_: Exception) {
            if (!dispatched) return@synchronized outcome(false, false, "Pengajuan belum dikirim. Periksa sesi, data, dan berkas lalu muat ulang.")
        }
        if (createDispatched) {
            try {
                val checked = load()
                if (checked.getJSONObject("profile").getString("id") == owner && checked.optLong("session_version") == expected.optLong("session_version") && matches(checked.optJSONObject("current"), marker!!)) {
                    clearPending(owner)
                    return@synchronized outcome(true, false, "Pengajuan terverifikasi pada status resmi akun Anda.", checked)
                }
            } catch (_: Exception) { /* No automatic resubmission after ambiguous transport/session loss. */ }
        }
        outcome(false, true, UNCERTAIN)
    }

    @JvmName("letterUrl")
    internal fun letterUrl(expected: JSONObject): String {
        val api = ParticipantApi(context, transport)
        if (api.sessionVersion != expected.optLong("session_version", -1) || api.participantId != expected.getJSONObject("profile").optString("id")) api.invalid()
        val current = normalize(api.read("/resignations/current")) ?: api.invalid()
        val id = current.opt("id") as? String ?: api.invalid()
        if (id != expected.optJSONObject("current")?.optString("id") || !Regex("[A-Za-z0-9_-]{1,256}").matches(id)) api.invalid()
        val url = api.read("/resignations/$id/letter").optJSONObject("data")?.opt("url") as? String ?: api.invalid()
        return ResignationPolicy.safeLetterUrl(url) ?: throw AttendanceRepositoryException("Alamat surat tidak aman; tidak dibuka.")
    }

    private fun normalize(root: JSONObject): JSONObject? {
        var value: Any? = if (root.has("data")) root.opt("data") else root
        if (value == null || value == JSONObject.NULL) return null
        if (value is JSONObject) {
            val objectValue = value
            for (key in listOf("data", "items", "resignations")) {
                if (objectValue.opt(key) is JSONArray) { value = objectValue.optJSONArray(key); break }
            }
        }
        if (value is JSONArray) value = if (value.length() == 0) null else value.opt(0)
        if (value == null || value == JSONObject.NULL) return null
        return value as? JSONObject ?: throw AttendanceRepositoryException("Status pengunduran diri belum dapat diverifikasi.")
    }
    private fun fingerprint(body: JSONObject): String {
        val raw = JSONArray(listOf(body.optString("category"), body.optString("reason"), body.optString("effective_date").take(10))).toString()
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
    private fun matches(current: JSONObject?, marker: JSONObject): Boolean = current != null &&
        current.optString("id").isNotBlank() && current.optString("id") != marker.optString("previous_id") &&
        current.optString("status").uppercase() in setOf("DRAFT", "SUBMITTED", "EFFECTIVE", "REJECTED", "CANCELLED") && fingerprint(current) == marker.optString("fingerprint") &&
        (!current.has("letter_file_id") || current.opt("letter_file_id") == marker.opt("file_id"))
    private fun preferences() = context!!.getSharedPreferences("resignation_dispatch_guard", Context.MODE_PRIVATE)
    private fun pending(owner: String): JSONObject? = if (context == null) testPending else preferences().getString(owner, null)?.let {
        try { JSONObject(it) } catch (_: Exception) { JSONObject().put("invalid", true) }
    }
    private fun savePending(owner: String, marker: JSONObject): Boolean = if (context == null) { testPending = marker; true }
        else preferences().edit().putString(owner, marker.toString()).commit()
    private fun clearPending(owner: String) { if (context == null) testPending = null else check(preferences().edit().remove(owner).commit()) }
    private fun elapsed() = if (context == null) 0L else SystemClock.elapsedRealtime()
    private fun outcome(success: Boolean, uncertain: Boolean, message: String, snapshot: JSONObject? = null) =
        JSONObject().put("success", success).put("uncertain", uncertain).put("message", message).put("snapshot", snapshot ?: JSONObject.NULL)

    companion object {
        private val MUTATION_LOCK = Any()
        // ponytail: ambiguous attempts stay locked across process death; operator verification is needed if current remains empty.
        private const val UNCERTAIN = "Hasil belum terverifikasi. Jangan kirim ulang. Muat ulang status; hubungi dukungan bila status tetap kosong."

        private fun validateHeader(input: InputStream, mime: String) {
            val bytes = ByteArray(8)
            var count = 0
            while (count < bytes.size) { val read = input.read(bytes, count, bytes.size - count); if (read < 0) break; if (read == 0) error("Berkas tidak terbaca."); count += read }
            require(when (mime) {
                "application/pdf" -> count >= 5 && String(bytes, 0, 5, Charsets.US_ASCII) == "%PDF-"
                "image/jpeg" -> count >= 3 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() && bytes[2] == 0xff.toByte()
                "image/png" -> count == 8 && bytes.contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 13, 10, 26, 10))
                else -> false
            }) { "Isi surat tidak sesuai PDF/JPG/PNG." }
        }
        internal fun writeMultipart(output: OutputStream, boundary: String, letter: ResignationLetter) {
            require(Regex("[A-Za-z0-9-]{1,80}").matches(boundary))
            require(letter.mime in ResignationPolicy.mimeTypes && letter.size in 1..ResignationPolicy.MAX_LETTER_BYTES)
            val extension = when (letter.mime) { "application/pdf" -> "pdf"; "image/jpeg" -> "jpg"; else -> "png" }
            fun text(value: String) = output.write(value.toByteArray(Charsets.UTF_8))
            text("--$boundary\r\nContent-Disposition: form-data; name=\"type\"\r\n\r\nRESIGNATION_LETTER\r\n")
            text("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"signed-letter.$extension\"\r\nContent-Type: ${letter.mime}\r\n\r\n")
            letter.open().use { input ->
                val header = java.io.PushbackInputStream(input, 8)
                val first = ByteArray(8)
                var n = 0
                while (n < 8) { val read = header.read(first, n, 8 - n); if (read < 0) break; if (read == 0) error("Berkas tidak terbaca."); n += read }
                validateHeader(java.io.ByteArrayInputStream(first, 0, n), letter.mime)
                header.unread(first, 0, n)
                val buffer = ByteArray(8192)
                var size = 0L
                while (true) {
                    val count = header.read(buffer)
                    if (count < 0) break
                    if (count == 0) error("Berkas tidak terbaca.")
                    size += count
                    require(size <= ResignationPolicy.MAX_LETTER_BYTES && size <= letter.size) { "Ukuran surat berubah/melebihi batas." }
                    output.write(buffer, 0, count)
                }
                require(size == letter.size) { "Ukuran surat berubah." }
            }
            text("\r\n--$boundary--\r\n")
        }
        private fun uploadLetter(letter: ResignationLetter, credentials: SessionVault.Credentials?): AttendanceResponse {
            val connection = URL("https://monev-api.maganghub.kemnaker.go.id/api/v1/files").openConnection() as HttpsURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 30_000
                connection.doOutput = true
                connection.setChunkedStreamingMode(8192)
                connection.setRequestProperty("Accept", "application/json")
                credentials?.let { connection.setRequestProperty("Authorization", "Bearer ${it.accessToken}"); if (it.refreshCookie.isNotEmpty()) connection.setRequestProperty("Cookie", it.refreshCookie) }
                val boundary = "Resignation-${UUID.randomUUID()}"
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                connection.outputStream.use { writeMultipart(it, boundary, letter) }
                val status = connection.responseCode
                val stream = if (status >= 400) connection.errorStream else connection.inputStream
                val body = stream?.use { input ->
                    val bytes = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(4096)
                    while (true) { val count = input.read(buffer); if (count < 0) break; require(bytes.size() + count <= 1_048_576); bytes.write(buffer, 0, count) }
                    bytes.toString("UTF-8")
                }.orEmpty()
                return AttendanceResponse(status, body, connection.getHeaderField("X-Authentication-Required")?.equals("true", true) == true)
            } finally { connection.disconnect() }
        }
    }
}

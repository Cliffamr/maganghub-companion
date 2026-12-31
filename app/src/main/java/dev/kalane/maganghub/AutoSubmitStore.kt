package dev.kalane.maganghub

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Small encrypted, process-safe store for templates, reports prepared for one date, and one approved send. */
class AutoSubmitStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun templates(): List<ReportTemplate> = synchronized(SessionVault.SESSION_LOCK) {
        readLocked().templates.map { it.copy() }
    }

    fun save(template: ReportTemplate) = synchronized(SessionVault.SESSION_LOCK) {
        require(validTemplate(template)) { "Template tidak valid." }
        val root = readLocked()
        val index = root.templates.indexOfFirst { it.id == template.id }
        if (index < 0) require(root.templates.size < MAX_TEMPLATES) { "Maksimal 20 template." }
        val updated = root.templates.toMutableList()
        if (index < 0) updated += template.copy() else updated[index] = template.copy()
        writeLocked(root.copy(templates = updated))
    }

    /** One validated encrypted commit; an existing dated authorization is never changed. */
    fun importTemplates(incoming: List<ReportTemplate>) = synchronized(SessionVault.SESSION_LOCK) {
        val root = readLocked()
        val merged = TemplateBackup.merge(root.templates, incoming)
        if (incoming.isNotEmpty()) writeLocked(root.copy(templates = merged))
    }

    fun delete(id: String) = synchronized(SessionVault.SESSION_LOCK) {
        require(AutoSubmitPolicy.validUuid(id)) { "ID template tidak valid." }
        val root = readLocked()
        val updated = root.templates.filterNot { it.id == id }
        val plan = withoutApproval(root.scheduled, id, "Jadwal dibatalkan karena template dihapus.")
        if (updated.size != root.templates.size || plan != root.scheduled) writeLocked(root.copy(templates = updated, scheduled = plan))
    }

    /** Reports the user wrote for one date each, oldest date first. An approval by another account counts as none. */
    fun dated(): List<DatedReport> = synchronized(SessionVault.SESSION_LOCK) {
        val owner = SessionVault(app).ownerId()
        readLocked().dated.map { if (owner != null && it.approvedBy != owner) it.copy(approvedBy = "") else it }.sortedBy { it.date }
    }

    /** One report per date, approved here only for a later date. Text set for sending today is locked until that is cancelled. */
    fun saveDated(report: DatedReport) = synchronized(SessionVault.SESSION_LOCK) {
        require(DatedReportPolicy.valid(report)) { "Laporan tanggal ini tidak valid." }
        require(!report.approved || SessionVault(app).ownerId() == report.approvedBy &&
            AppState(app).today().let { it.isNotEmpty() && report.date > it }) { "Persetujuan ini hanya untuk tanggal yang akan datang pada akun yang masuk." }
        val root = readLocked()
        require(root.dated.none { it.date == report.date && it.id != report.id }) { "Sudah ada laporan untuk tanggal ini." }
        val previous = root.dated.firstOrNull { it.id == report.id }
        if (previous == report) return@synchronized
        require(root.scheduled?.let { it.templateId == report.id && it.state in setOf("ARMED", "CLAIMED") } != true) {
            "Laporan ini sudah disetujui. Batalkan jadwal sebelum mengubah isinya."
        }
        require(previous != null || root.dated.size < DatedReportPolicy.MAX_REPORTS) {
            "Maksimal ${DatedReportPolicy.MAX_REPORTS} laporan bertanggal. Hapus yang sudah lewat."
        }
        writeLocked(root.copy(dated = root.dated.filterNot { it.id == report.id } + report))
    }

    fun deleteDated(id: String) = synchronized(SessionVault.SESSION_LOCK) {
        require(AutoSubmitPolicy.validUuid(id)) { "ID laporan tidak valid." }
        val root = readLocked()
        val updated = root.dated.filterNot { it.id == id }
        val plan = withoutApproval(root.scheduled, id, "Jadwal dibatalkan karena laporan tanggal ini dihapus.")
        if (updated.size != root.dated.size || plan != root.scheduled) writeLocked(root.copy(dated = updated, scheduled = plan))
    }

    /** The user takes back the approval of one report that is not set for sending yet. */
    fun withdraw(id: String) = synchronized(SessionVault.SESSION_LOCK) {
        val root = readLocked()
        if (root.dated.any { it.id == id && it.approved }) writeLocked(root.copy(dated = unapproved(root.dated, id)))
    }

    /** [id] null takes every approval back. */
    private fun unapproved(reports: List<DatedReport>, id: String? = null) =
        reports.map { if (id == null || it.id == id) it.copy(approvedBy = "") else it }

    private fun withoutApproval(plan: ScheduledReport?, source: String, message: String): ScheduledReport? =
        if (plan?.templateId == source && plan.state == "ARMED") plan.copy(state = "CANCELLED", message = message) else plan

    fun scheduled(): ScheduledReport? = synchronized(SessionVault.SESSION_LOCK) {
        readLocked().scheduled?.copy()
    }

    fun arm(report: ScheduledReport) = synchronized(SessionVault.SESSION_LOCK) {
        require(report.state == "ARMED") { "Laporan belum diaktifkan." }
        require(validReport(report)) { "Laporan terjadwal tidak valid." }
        require(SessionVault(app).hasSession()) { "Login resmi diperlukan." }
        require(AppState(app).sessionVersion == report.sessionVersion) { "Sesi laporan sudah berubah." }
        val root = readLocked()
        val prepared = root.dated.firstOrNull { it.id == report.templateId }
        val clock = AppState(app).serverClock()
        // Only an approval that already exists may still start after the send time, inside the window.
        val start = if (prepared?.approvedBy == report.ownerId) AutoSubmitPolicy.startDelay(clock, report.date, report.sendMinute)
            else AutoSubmitPolicy.delay(clock, report.date, report.sendMinute)
        require(start != null) {
            "Jadwal harus dibuat sebelum ${AutoSubmitPolicy.timeLabel(report.sendMinute)} menurut waktu server hari ini."
        }
        require(prepared != null || report.leaveReason == null && root.templates.any { it.id == report.templateId && !it.isLeave }) { "Template tidak ditemukan." }
        // A prepared report is approved for its own date and time with exactly the text that was saved.
        require(prepared == null || (prepared.date == report.date && prepared.activity == report.activity &&
            prepared.lesson == report.lesson && prepared.obstacles == report.obstacles && prepared.leaveReason == report.leaveReason &&
            (prepared.sendMinute == null || prepared.sendMinute == report.sendMinute))) {
            "Laporan ini khusus untuk tanggal lain, atau isi atau jamnya sudah berubah."
        }
        val existing = root.scheduled
        if (existing != null) {
            require(existing.state != "CLAIMED") { "Laporan sedang diproses; periksa riwayat." }
            val sameAccountDate = existing.ownerId == report.ownerId && existing.date == report.date
            require(!(sameAccountDate && existing.state in TERMINAL_DUPLICATE_STATES)) {
                "Laporan tanggal ini sudah memiliki hasil." 
            }
            // One left over from an earlier date can no longer be sent, so it does not hold up today's report.
            require(existing.state != "ARMED" || existing.date < report.date) { "Sudah ada jadwal aktif." }
        }
        writeLocked(root.copy(scheduled = report, dated = root.dated.map {
            if (it.id == report.templateId) it.copy(approvedBy = report.ownerId, sendMinute = report.sendMinute) else it
        }))
    }

    fun claim(id: String, version: Long): ScheduledReport? = synchronized(SessionVault.SESSION_LOCK) {
        if (!AutoSubmitPolicy.validUuid(id) || version < 0L || !SessionVault(app).hasSession()) return@synchronized null
        if (AppState(app).sessionVersion != version) return@synchronized null
        val root = readLocked()
        val plan = root.scheduled ?: return@synchronized null
        if (plan.id != id || plan.state != "ARMED" || plan.sessionVersion != version) return@synchronized null
        val claimed = plan.copy(state = "CLAIMED")
        writeLocked(root.copy(scheduled = claimed))
        claimed
    }

    fun finish(id: String, state: String, message: String) = synchronized(SessionVault.SESSION_LOCK) {
        require(state in FINISH_STATES) { "Status hasil tidak valid." }
        require(message.isNotBlank() && message.length <= MAX_MESSAGE) { "Pesan hasil tidak valid." }
        val root = readLocked()
        val plan = root.scheduled ?: return@synchronized
        if (plan.id != id || plan.state != "CLAIMED") return@synchronized
        require(listOfNotNull(plan.activity, plan.lesson, plan.obstacles, plan.leaveReason).none { it.isNotEmpty() && message.contains(it) }) {
            "Pesan hasil tidak boleh memuat isi laporan."
        }
        // A confirmed prepared report is finished; its text stays in the official history and in the result below.
        // Any other result uses the approval up, so nothing tries again without the user.
        val dated = if (state == "SENT") root.dated.filterNot { it.id == plan.templateId } else unapproved(root.dated, plan.templateId)
        writeLocked(root.copy(dated = dated, scheduled = plan.copy(state = state, message = message)))
    }

    /** The user's own decision: the approval goes too, so the report is not sent unless it is approved again. */
    fun cancel() = stop("Jadwal dibatalkan oleh pengguna.", keepApproval = false)

    /** A technical stop, such as a lost server clock. A dated report stays approved and is set again once that is solved. */
    fun interrupt(message: String) = stop(message, keepApproval = true)

    private fun stop(message: String, keepApproval: Boolean) = synchronized(SessionVault.SESSION_LOCK) {
        val root = readLocked()
        val plan = root.scheduled ?: return@synchronized
        val next = when (plan.state) {
            "ARMED" -> plan.copy(state = "CANCELLED", message = message)
            "CLAIMED" -> plan.copy(state = "UNCERTAIN", message = "Permintaan yang sudah terkirim tidak bisa dibatalkan.")
            else -> return@synchronized
        }
        writeLocked(root.copy(scheduled = next, dated = if (keepApproval && plan.state == "ARMED") root.dated else unapproved(root.dated, plan.templateId)))
    }

    /** Logout takes back every approval without deleting templates or reports the user wrote. */
    fun clearSchedule() = synchronized(SessionVault.SESSION_LOCK) {
        val root = readLocked()
        if (root.scheduled != null || root.dated.any { it.approved }) writeLocked(root.copy(scheduled = null, dated = unapproved(root.dated)))
    }

    fun clear() = synchronized(SessionVault.SESSION_LOCK) {
        if (!prefs.edit().remove(KEY_CIPHERTEXT).remove(KEY_IV).commit()) {
            throw IllegalStateException("Tidak dapat menghapus penyimpanan otomatis")
        }
    }

    private fun validTemplate(template: ReportTemplate): Boolean =
        AutoSubmitPolicy.validUuid(template.id) && AutoSubmitPolicy.validTemplateFields(template)

    private fun validReport(report: ScheduledReport): Boolean =
        AutoSubmitPolicy.validUuid(report.id) && AutoSubmitPolicy.validDate(report.date) &&
            AutoSubmitPolicy.validUuid(report.ownerId) && report.sessionVersion >= 0L &&
            AutoSubmitPolicy.validUuid(report.templateId) &&
            report.state == "ARMED" && AutoSubmitPolicy.validSendMinute(report.sendMinute) &&
            AutoSubmitPolicy.validReportFields(report.activity, report.lesson, report.obstacles, report.leaveReason) &&
            report.message.length <= MAX_MESSAGE

    private fun readLocked(): Root {
        val encoded = prefs.getString(KEY_CIPHERTEXT, null)
        val encodedIv = prefs.getString(KEY_IV, null)
        if (encoded == null && encodedIv == null) return Root(emptyList(), emptyList(), null)
        if (encoded.isNullOrBlank() || encodedIv.isNullOrBlank() ||
            encoded.length > MAX_ENCODED || encodedIv.length > MAX_ENCODED
        ) throw IllegalStateException("Penyimpanan otomatis rusak")
        return try {
            val encrypted = Base64.decode(encoded, Base64.DEFAULT)
            val iv = Base64.decode(encodedIv, Base64.DEFAULT)
            if (iv.size != GCM_IV_SIZE || encrypted.isEmpty() || encrypted.size > MAX_BLOB) throw IllegalStateException("Penyimpanan otomatis rusak")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, iv))
            cipher.updateAAD(AAD.toByteArray(StandardCharsets.UTF_8))
            decodeRoot(JSONObject(String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)))
        } catch (error: IllegalStateException) {
            throw error
        } catch (_: Exception) {
            throw IllegalStateException("Penyimpanan otomatis rusak")
        }
    }

    private fun writeLocked(root: Root) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(AAD.toByteArray(StandardCharsets.UTF_8))
        val encrypted = cipher.doFinal(encodeRoot(root).toString().toByteArray(StandardCharsets.UTF_8))
        require(encrypted.size <= MAX_BLOB) { "Penyimpanan otomatis terlalu besar." }
        val committed = prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
        if (!committed) throw IllegalStateException("Tidak dapat menyimpan jadwal otomatis")
    }

    private fun encodeRoot(root: Root): JSONObject {
        val templates = JSONArray()
        root.templates.forEach { template ->
            val item = JSONObject().put("id", template.id).put("name", template.name)
                .put("activity", template.activity).put("lesson", template.lesson).put("obstacles", template.obstacles)
            if (template.weekdays.isNotEmpty()) item.put("weekdays", AutoSubmitPolicy.weekdayCodes(template.weekdays))
            template.leaveReason?.let { item.put("leaveReason", it) }
            templates.put(item)
        }
        val result = JSONObject().put("version", 1).put("templates", templates)
        if (root.dated.isNotEmpty()) result.put("dated", JSONArray().apply {
            root.dated.forEach {
                val item = JSONObject().put("id", it.id).put("date", it.date).put("activity", it.activity)
                    .put("lesson", it.lesson).put("obstacles", it.obstacles)
                if (it.sendMinute != null) item.put("send_minute", it.sendMinute)
                if (it.source.isNotEmpty()) item.put("source", it.source)
                it.leaveReason?.let { reason -> item.put("leaveReason", reason) }
                if (it.approved) item.put("approved_by", it.approvedBy)
                put(item)
            }
        })
        root.scheduled?.let { result.put("scheduled", encodeReport(it)) }
        return result
    }

    private fun encodeReport(report: ScheduledReport): JSONObject = JSONObject()
        .put("id", report.id).put("date", report.date).put("owner_id", report.ownerId)
        .put("session_version", report.sessionVersion).put("template_id", report.templateId)
        .put("activity", report.activity).put("lesson", report.lesson).put("obstacles", report.obstacles)
        .put("state", report.state).put("message", report.message).put("send_minute", report.sendMinute)
        .putOpt("leaveReason", report.leaveReason)

    private fun decodeRoot(root: JSONObject): Root {
        require(root.optInt("version", -1) == 1 && root.opt("templates") is JSONArray) { "Penyimpanan otomatis rusak" }
        val array = root.getJSONArray("templates")
        if (array.length() > MAX_TEMPLATES) throw IllegalStateException("Penyimpanan otomatis rusak")
        val templates = ArrayList<ReportTemplate>(array.length())
        val ids = HashSet<String>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: throw IllegalStateException("Penyimpanan otomatis rusak")
            val template = ReportTemplate(
                requiredString(item, "id"), requiredString(item, "name"), requiredString(item, "activity"),
                requiredString(item, "lesson"), requiredString(item, "obstacles"),
                when (val raw = item.opt("weekdays")) {
                    null -> emptySet()
                    is String -> AutoSubmitPolicy.parseWeekdays(raw) ?: throw IllegalStateException("Penyimpanan otomatis rusak")
                    else -> throw IllegalStateException("Penyimpanan otomatis rusak")
                },
                if (item.has("leaveReason")) requiredString(item, "leaveReason") else null
            )
            if (!validTemplate(template) || !ids.add(template.id)) throw IllegalStateException("Penyimpanan otomatis rusak")
            templates += template
        }
        val scheduledValue = root.opt("scheduled")
        val scheduled = when {
            scheduledValue == null || scheduledValue == JSONObject.NULL -> null
            scheduledValue is JSONObject -> decodeReport(scheduledValue)
            else -> throw IllegalStateException("Penyimpanan otomatis rusak")
        }
        return Root(templates, decodeDated(root.opt("dated")), scheduled)
    }

    /** Stores written before prepared reports existed have no "dated" key. */
    private fun decodeDated(value: Any?): List<DatedReport> {
        if (value == null) return emptyList()
        if (value !is JSONArray || value.length() > DatedReportPolicy.MAX_REPORTS) throw IllegalStateException("Penyimpanan otomatis rusak")
        val reports = (0 until value.length()).map { index ->
            val item = value.optJSONObject(index) ?: throw IllegalStateException("Penyimpanan otomatis rusak")
            DatedReport(requiredString(item, "id"), requiredString(item, "date"), requiredString(item, "activity"),
                requiredString(item, "lesson"), requiredString(item, "obstacles"),
                // Reports saved by 0.21.0 have neither key: they follow the default time and have no template.
                when (val raw = item.opt("send_minute")) {
                    null -> null
                    is Int -> raw
                    else -> throw IllegalStateException("Penyimpanan otomatis rusak")
                },
                if (item.has("source")) requiredString(item, "source") else "",
                // Reports saved before 0.24.0 were never approved in advance, so they still ask on their own date.
                if (item.has("approved_by")) requiredString(item, "approved_by") else "",
                if (item.has("leaveReason")) requiredString(item, "leaveReason") else null)
        }
        if (!reports.all(DatedReportPolicy::valid) || reports.distinctBy { it.id }.size != reports.size ||
            reports.distinctBy { it.date }.size != reports.size) throw IllegalStateException("Penyimpanan otomatis rusak")
        return reports
    }

    private fun decodeReport(item: JSONObject): ScheduledReport {
        val report = ScheduledReport(
            requiredString(item, "id"), requiredString(item, "date"), requiredString(item, "owner_id"),
            requiredLong(item, "session_version"),
            requiredString(item, "template_id"), requiredString(item, "activity"), requiredString(item, "lesson"),
            requiredString(item, "obstacles"), requiredString(item, "state"), requiredString(item, "message"),
            // Records saved before 0.8.1 have no send_minute and were always 23.00.
            when (val raw = item.opt("send_minute")) {
                null -> AutoSubmitPolicy.DEFAULT_SEND_MINUTE
                is Int -> raw
                else -> throw IllegalStateException("Penyimpanan otomatis rusak")
            },
            if (item.has("leaveReason")) requiredString(item, "leaveReason") else null
        )
        if (!validReportStored(report)) throw IllegalStateException("Penyimpanan otomatis rusak")
        return report
    }

    private fun validReportStored(report: ScheduledReport): Boolean =
        AutoSubmitPolicy.validUuid(report.id) && AutoSubmitPolicy.validDate(report.date) &&
            AutoSubmitPolicy.validUuid(report.ownerId) && report.sessionVersion >= 0L &&
            AutoSubmitPolicy.validUuid(report.templateId) && report.state in ALL_STATES &&
            AutoSubmitPolicy.validSendMinute(report.sendMinute) &&
            AutoSubmitPolicy.validReportFields(report.activity, report.lesson, report.obstacles, report.leaveReason) &&
            report.message.length <= MAX_MESSAGE

    private fun requiredString(item: JSONObject, key: String): String =
        if (item.has(key) && item.opt(key) is String) item.optString(key) else throw IllegalStateException("Penyimpanan otomatis rusak")

    private fun requiredLong(item: JSONObject, key: String): Long = when (val value = item.opt(key)) {
        is Int -> value.toLong()
        is Long -> value
        else -> throw IllegalStateException("Penyimpanan otomatis rusak")
    }

    /** A missing key is created only when nothing encrypted exists yet; otherwise the stored data is kept untouched. */
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        check(create && !prefs.contains(KEY_CIPHERTEXT)) { "Kunci penyimpanan otomatis tidak tersedia; data terenkripsi dipertahankan." }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(false).build())
        return generator.generateKey()
    }

    private data class Root(val templates: List<ReportTemplate>, val dated: List<DatedReport>, val scheduled: ScheduledReport?)

    internal companion object {
        const val PREFS = "maganghub_auto_submit"
        const val KEY_ALIAS = "maganghub_auto_submit_aes"
        const val KEY_CIPHERTEXT = "ciphertext"
        const val KEY_IV = "iv"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val AAD = "maganghub.auto_submit.v1"
        const val GCM_IV_SIZE = 12
        const val MAX_BLOB = 1_048_576
        const val MAX_ENCODED = 1_400_000
        const val MAX_TEMPLATES = 20
        const val MAX_MESSAGE = 512
        val FINISH_STATES = setOf("SENT", "FAILED", "UNCERTAIN", "SKIPPED")
        val ALL_STATES = FINISH_STATES + setOf("ARMED", "CLAIMED", "CANCELLED")
        val TERMINAL_DUPLICATE_STATES = setOf("UNCERTAIN", "SENT", "CLAIMED")
    }
}
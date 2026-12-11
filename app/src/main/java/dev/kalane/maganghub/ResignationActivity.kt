package dev.kalane.maganghub

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import org.json.JSONObject
import java.util.concurrent.Executors

/** Entire form/status native. Only an explicitly requested document opens externally. */
class ResignationActivity : ParticipantScreenActivity() {
    override val screenTitle = "Pengunduran Diri"
    private val worker = Executors.newSingleThreadExecutor()
    private var generation = 0
    private var alive = true
    private var loading = false
    private var busy = false
    private var attempted = false
    private var formOpen = false
    private var loadedDraft = false
    private var snapshot: JSONObject? = null
    private var draft = JSONObject()
    private var draftOwner = ""
    private var draftSession = -1L
    private var document: Uri? = null
    private var letterName = ""
    private var letterMime = ""
    private var letterSize = 0L
    private var reason: EditText? = null
    private var effective: EditText? = null
    private var category: Spinner? = null
    private var fileLabel: TextView? = null
    private var errorLabel: TextView? = null
    private var confirmation: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
            draftOwner = it.getString("draft_owner").orEmpty()
            draftSession = it.getLong("draft_session", -1)
            attempted = it.getBoolean("attempted")
            formOpen = it.getBoolean("form_open")
            loadedDraft = it.getBoolean("loaded_draft")
            draft = runCatching { JSONObject(it.getString("draft") ?: "{}") }.getOrDefault(JSONObject())
            document = it.getString("document")?.let(Uri::parse)?.takeIf { uri -> uri.scheme == "content" }
            letterName = it.getString("letter_name").orEmpty()
            letterMime = it.getString("letter_mime").orEmpty()
            letterSize = it.getLong("letter_size")
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        captureDraft()
        outState.putString("draft_owner", draftOwner)
        outState.putLong("draft_session", draftSession)
        outState.putBoolean("attempted", attempted)
        outState.putBoolean("form_open", formOpen)
        outState.putBoolean("loaded_draft", loadedDraft)
        outState.putString("draft", draft.toString())
        outState.putString("document", document?.toString())
        outState.putString("letter_name", letterName)
        outState.putString("letter_mime", letterMime)
        outState.putLong("letter_size", letterSize)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        alive = false
        generation++
        confirmation?.dismiss()
        // Dispatch may already be committed; never interrupt then silently enable a recreated send button.
        worker.shutdown()
        super.onDestroy()
    }

    override fun reload() {
        if (loading || busy) return
        captureDraft()
        loading = true
        val request = ++generation
        heading(); message("Memuat status resmi…")
        val app = applicationContext
        worker.execute {
            try {
                val result = ResignationRepository(app).load()
                runOnUiThread {
                    if (!alive || request != generation) return@runOnUiThread
                    loading = false
                    if (result.optLong("session_version", -1) != AppState(app).sessionVersion) { showError("Sesi berubah; muat ulang."); return@runOnUiThread }
                    renderResignation(result)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (alive && request == generation) {
                        loading = false
                        showError(if (error is AttendanceRepositoryException) error.message.orEmpty() else "Status belum dapat dimuat. Periksa koneksi dan coba lagi.")
                    }
                }
            }
        }
    }
    private fun showError(text: String) {
        resetForm()
        snapshot = null
        heading(); message(text)
        body.addView(NativeUi.button(this, "Coba lagi", false) { reload() })
        body.addView(NativeUi.button(this, "Login resmi", false) { startActivity(Intent(this, LoginActivity::class.java)) })
    }

    /** Internal rendering seam accepts no fixtures from production intents or app preferences. */
    @JvmName("renderResignation")
    internal fun renderResignation(data: JSONObject) {
        val owner = data.optJSONObject("profile")?.optString("id").orEmpty()
        val session = data.optLong("session_version", -1)
        if (draftOwner.isNotEmpty() && (draftOwner != owner || draftSession != session)) {
            resetForm()
            attempted = false
            confirmation?.dismiss()
        }
        draftOwner = owner
        draftSession = session
        snapshot = data
        heading()
        reason = null; effective = null; category = null; errorLabel = null; fileLabel = null
        val current = data.optJSONObject("current")
        if (current != null) {
            val status = ResignationPolicy.displayStatus(current, data.optString("today"))
            card("Status: ${ResignationPolicy.statusLabel(status)}", listOf(
                "Kategori: ${ResignationPolicy.categories[current.optString("category")] ?: current.optString("category").ifBlank { "Belum tersedia" }}",
                "Alasan: ${current.optString("reason").ifBlank { "Belum tersedia" }}",
                "Tanggal efektif: ${current.optString("effective_date").ifBlank { "Belum tersedia" }}",
                "Diajukan pada: ${current.optString("submitted_at").ifBlank { current.optString("created_at").ifBlank { "Belum tersedia" } }}"
            ).joinToString("\n\n"))
            message(when (status) {
                "EFFECTIVE" -> "Pengunduran diri Anda sudah berlaku. Aktivitas baru tidak tersedia; riwayat tetap dapat dibaca."
                "CANCELLED", "REJECTED" -> "Pengajuan sebelumnya ${ResignationPolicy.statusLabel(status).lowercase()}. Pengajuan baru tersedia bila akun masih aktif."
                else -> "Pengajuan Anda sudah tercatat. Hubungi mentor jika perlu mengajukan pembatalan."
            })
            card("Pembatalan pengunduran diri", ResignationPolicy.cancellationSummary(current, data.optString("today")))
            body.addView(NativeUi.button(this, "Lihat Surat Pengunduran Diri", false) { viewLetter(data) })
        } else message("Belum ada pengajuan pengunduran diri.")
        data.optString("block_reason").takeIf { it.isNotBlank() }?.let { message(it) }
        if (current != null && !data.optBoolean("uncertain")) attempted = false
        if (data.optBoolean("uncertain") || attempted) {
            formOpen = false
            message("Pengiriman sebelumnya belum terverifikasi. Jangan kirim ulang. Muat ulang status; hubungi dukungan bila status tetap kosong.")
        } else if (ResignationPolicy.canCreate(data)) {
            if (formOpen) renderForm(data) else body.addView(NativeUi.button(this, "Ajukan Pengunduran Diri", false) {
                formOpen = true
                if (!loadedDraft) draft.put("effective_date", data.optString("minimum_date"))
                renderResignation(data)
            })
        } else if (current == null) message("Pengajuan baru hanya tersedia bagi peserta magang aktif.")
        body.addView(NativeUi.button(this, "Muat ulang status", false) { formOpen = false; reload() })
    }

    private fun renderForm(data: JSONObject) {
        val form = card("Form Pengunduran Diri")
        fun label(text: String) = form.addView(NativeUi.text(this, text, 15, bold = true))
        label("Kategori (wajib)")
        val keys = listOf("") + ResignationPolicy.categories.keys
        category = Spinner(this).apply {
            adapter = ArrayAdapter(this@ResignationActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Pilih kategori") + ResignationPolicy.categories.values)
            setSelection(keys.indexOf(draft.optString("category")).coerceAtLeast(0))
            contentDescription = "Kategori pengunduran diri"
            minimumHeight = dp(48)
        }.also { form.addView(it) }
        label("Alasan (20–1000 karakter)")
        reason = EditText(this).apply {
            id = View.generateViewId()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            filters = arrayOf(InputFilter.LengthFilter(1000))
            minLines = 3
            hint = "Jelaskan alasan pengunduran diri"
            setText(draft.optString("reason"))
            contentDescription = "Alasan pengunduran diri, minimal 20 maksimal 1000 karakter"
        }.also { form.addView(it) }
        label("Tanggal efektif (YYYY-MM-DD)")
        effective = EditText(this).apply {
            id = View.generateViewId()
            inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(10))
            setText(draft.optString("effective_date").ifBlank { data.optString("minimum_date") })
            contentDescription = "Tanggal efektif YYYY-MM-DD"
        }.also { form.addView(it) }
        form.addView(NativeUi.text(this, "Minimal ${data.optString("minimum_date")}. Jika kehadiran hari ini sudah diisi, tanggal efektif paling cepat besok.", 14, NativeUi.MUTED))
        form.addView(NativeUi.text(this, "Surat bertanda tangan wajib PDF/JPG/JPEG/PNG, maksimum 50 MiB. Pastikan surat sudah ditandatangani.", 14))
        fileLabel = NativeUi.text(this, selectedFileText(), 14).also { form.addView(it) }
        form.addView(NativeUi.button(this, "Pilih surat bertanda tangan", false) { pickLetter() })
        errorLabel = NativeUi.text(this, "", 14, NativeUi.DANGER).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }.also { form.addView(it) }
        form.addView(NativeUi.button(this, "Kirim Pengajuan") { confirmSubmission() })
        form.addView(NativeUi.button(this, "Batal form", false) {
            resetForm()
            renderResignation(data)
        })
        loadedDraft = true
    }
    private fun selectedFileText() = if (document == null) "Belum ada surat dipilih." else "$letterName (${letterSize} byte)"
    private fun captureDraft() {
        if (!formOpen || !loadedDraft) return
        reason?.let { draft.put("reason", it.text.toString()) }
        effective?.let { draft.put("effective_date", it.text.toString()) }
        category?.let { draft.put("category", (listOf("") + ResignationPolicy.categories.keys).getOrElse(it.selectedItemPosition) { "" }) }
    }
    private fun resetForm() {
        formOpen = false; loadedDraft = false; draft = JSONObject(); document = null
        letterName = ""; letterMime = ""; letterSize = 0
        reason = null; effective = null; category = null
    }
    private fun pickLetter() {
        if (busy || attempted) return
        captureDraft()
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, ResignationPolicy.mimeTypes.toTypedArray())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, PICK_LETTER)
        } catch (_: ActivityNotFoundException) { errorLabel?.text = "Pemilih dokumen sistem tidak tersedia." }
    }
    @Deprecated("Framework Activity result API; no new dependencies.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_LETTER || resultCode != RESULT_OK || busy || attempted) return
        val uri = data?.data?.takeIf { it.scheme == "content" } ?: return
        val app = applicationContext
        val version = snapshot?.optLong("session_version", -1) ?: return
        val request = ++generation
        busy = true
        document = null; letterName = ""; letterMime = ""; letterSize = 0
        fileLabel?.text = "Memeriksa surat…"
        worker.execute {
            try {
                val mime = app.contentResolver.getType(uri) ?: error("Jenis berkas tidak diketahui.")
                require(mime in ResignationPolicy.mimeTypes)
                var name = "Surat dipilih"
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) name = cursor.getString(0).orEmpty().filterNot { it.isISOControl() }.take(180)
                }
                var size = 0L
                app.contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = ByteArray(8192)
                    while (true) {
                        val count = input.read(bytes)
                        if (count < 0) break
                        require(count > 0)
                        size += count
                        require(size <= ResignationPolicy.MAX_LETTER_BYTES)
                    }
                } ?: error("Berkas tidak dapat dibaca.")
                require(size > 0)
                runOnUiThread {
                    if (alive && request == generation && version == AppState(app).sessionVersion && !attempted) {
                        busy = false
                        document = uri; letterMime = mime; letterName = name; letterSize = size
                        fileLabel?.text = selectedFileText()
                    }
                }
            } catch (_: Exception) {
                runOnUiThread { if (alive && request == generation) { busy = false; fileLabel?.text = "Surat tidak dipilih."; errorLabel?.text = "Surat harus dapat dibaca, PDF/JPG/JPEG/PNG, maksimum 50 MiB." } }
            }
        }
    }
    private fun confirmSubmission() {
        val data = snapshot ?: return
        if (busy || attempted || confirmation?.isShowing == true) return
        captureDraft()
        val input = JSONObject(draft.toString()).put("mime", letterMime).put("size", letterSize)
        val errors = ResignationPolicy.errors(data, input, true)
        if (document == null || errors.isNotEmpty()) {
            errorLabel?.text = (errors + if (document == null) listOf("Pilih surat bertanda tangan.") else emptyList()).joinToString("\n")
            return
        }
        confirmation = AlertDialog.Builder(this)
            .setTitle("Yakin ingin mengundurkan diri?")
            .setMessage("Setelah pengunduran diri berlaku, Anda tidak dapat melanjutkan program ini atau mengikuti batch berikutnya. Periksa kembali data dan surat Anda sebelum mengirim.\n\nKategori: ${ResignationPolicy.categories[input.optString("category")]}\nTanggal efektif: ${input.optString("effective_date")}\nSurat: $letterName")
            .setNegativeButton("Periksa kembali", null)
            .setPositiveButton("Ya, Kirim Pengajuan") { _, _ -> submit(data, input) }
            .create().also { it.show() }
    }
    private fun submit(data: JSONObject, input: JSONObject) {
        val uri = document ?: return
        if (busy || attempted) return
        busy = true; attempted = true; formOpen = false
        confirmation = null
        val request = ++generation
        val app = applicationContext
        val repository = ResignationRepository(app)
        val letter = ResignationLetter(letterName, letterMime, letterSize) {
            app.contentResolver.openInputStream(uri) ?: error("Surat tidak dapat dibaca.")
        }
        heading(); message("Mengirim pengajuan setelah konfirmasi Anda. Jangan kirim ulang; status akan dibaca kembali.")
        worker.execute {
            val result = repository.submit(data, input, letter, true)
            val sameSession = data.optLong("session_version", -1) == AppState(app).sessionVersion
            runOnUiThread {
                if (!alive || request != generation) return@runOnUiThread
                busy = false
                if (!sameSession) { resetForm(); showError("Sesi berubah. Hasil pengiriman belum terverifikasi; periksa status melalui akun semula."); return@runOnUiThread }
                attempted = result.optBoolean("uncertain")
                if (result.optBoolean("success")) resetForm()
                val checked = result.optJSONObject("snapshot")
                if (checked != null) renderResignation(checked) else { heading(); message(result.optString("message")); body.addView(NativeUi.button(this, "Muat ulang status", false) { reload() }) }
                if (checked != null) message(result.optString("message"))
            }
        }
    }
    private fun viewLetter(data: JSONObject) {
        if (busy) return
        busy = true
        val app = applicationContext
        worker.execute {
            try {
                val url = ResignationRepository(app).letterUrl(data)
                runOnUiThread {
                    if (!alive) return@runOnUiThread
                    busy = false
                    if (data.optLong("session_version", -1) != AppState(app).sessionVersion) { showError("Sesi berubah; surat tidak dibuka."); return@runOnUiThread }
                    try {
                        // No bearer/cookies/headers/referrer/ClipData: public signed document URL only.
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
                    } catch (_: ActivityNotFoundException) { message("Tidak ada aplikasi untuk membuka surat HTTPS.") }
                }
            } catch (_: Exception) {
                runOnUiThread { if (alive) { busy = false; message("Surat belum dapat dibuka dengan aman. Muat ulang status lalu coba lagi.") } }
            }
        }
    }
    private companion object { const val PICK_LETTER = 501 }
}

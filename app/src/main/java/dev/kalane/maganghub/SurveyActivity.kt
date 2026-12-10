package dev.kalane.maganghub

import android.app.AlertDialog
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

/** Native controls only. Unsupported schema blocks the entire form, never partial submission. */
class SurveyActivity : ParticipantScreenActivity() {
    override val screenTitle = "Survei"
    private class Memory(context: android.content.Context) {
        val sessionVersion = AppState(context).sessionVersion
        val credentials = SessionVault(context).credentials()
        var repository: SurveyRepository? = null
        var detail: JSONObject? = null
        var answers = JSONObject()
        var sending = false
        var result: SurveyRepository.Submission? = null
        val results = mutableMapOf<String, SurveyRepository.Submission>()
    }
    private lateinit var memory: Memory
    private val writer = Executors.newSingleThreadExecutor()
    private var alive = true
    private var formReady = false
    private var status: TextView? = null
    private val bindings = mutableListOf<Triple<String, View, List<View>>>()
    private var batches = emptyList<JSONObject>()
    private var policy: SurveySchemaPolicy? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        memory = lastNonConfigurationInstance as? Memory ?: Memory(this)
        super.onCreate(savedInstanceState)
    }
    @Deprecated("Native memory-only draft retention; no answers saved to disk or intents.")
    override fun onRetainNonConfigurationInstance(): Any = memory
    override fun onDestroy() { alive = false; writer.shutdown(); super.onDestroy() }

    override fun reload() {
        if (memory.sessionVersion != AppState(this).sessionVersion || memory.credentials != SessionVault(this).credentials()) {
            memory = Memory(this); policy = null; bindings.clear(); batches = emptyList(); formReady = false; status = null
        }
        if (memory.sending) {
            heading(); message("Pengiriman sedang berlangsung; jangan kirim ulang.")
            body.addView(NativeUi.button(this, "Muat ulang status", false) { reload() })
            return
        }
        val retained = memory
        loadData({
            val repository = retained.repository ?: SurveyRepository(applicationContext).also { retained.repository = it }
            repository.load()
        }, { if (memory === retained) renderList(it) })
    }

    private fun renderList(rows: List<JSONObject>) {
        batches = rows
        heading(); formReady = false
        if (rows.isEmpty()) { message("Survei belum tersedia. Pengelola akan membuka survei untuk batch Anda."); return }
        val chosen = rows.firstOrNull { SurveyRepository.truthy(it.opt("is_current")) }
            ?: rows.firstOrNull { it.opt("state") == "AVAILABLE" } ?: rows.first()
        val holder = NativeUi.column(this)
        if (rows.size > 1) {
            body.addView(NativeUi.text(this, "Batch magang", 15, bold = true))
            val spinner = Spinner(this)
            spinner.contentDescription = "Pilih batch survei"
            spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, rows.map(::label))
            spinner.setSelection(rows.indexOf(chosen))
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { showRow(rows[position], holder) }
            }
            body.addView(spinner)
        }
        body.addView(holder)
        showRow(chosen, holder)
    }
    private fun label(row: JSONObject): String = (row.optString("schedule_label").trim().takeIf { it.isNotEmpty() && it != "null" } ?: "Batch magang") + " — " + when (row.opt("state")) {
        "COMPLETED" -> "selesai"
        "NOT_OPEN" -> "belum dibuka"
        else -> "belum diisi"
    }
    private fun showRow(row: JSONObject, holder: LinearLayout) {
        holder.removeAllViews()
        when (row.opt("state")) {
            "NOT_OPEN" -> holder.addView(NativeUi.text(this, "Survei belum dibuka. ${date(row.opt("opens_at"))}"))
            "COMPLETED" -> {
                memory.detail = null; memory.answers = JSONObject()
                holder.addView(NativeUi.text(this, "Survei selesai. Jawaban tidak dapat diubah. ${date(row.opt("submitted_at"))}"))
            }
            "AVAILABLE" -> loadData({
                val repository = memory.repository ?: throw AttendanceRepositoryException("Login resmi diperlukan.")
                repository.detail(row.get("id"))
            }, ::renderSurvey)
            else -> holder.addView(NativeUi.text(this, "Status survei belum dikenali; pengiriman diblokir."))
        }
    }
    private fun date(value: Any?): String {
        if (value == null || value == JSONObject.NULL) return ""
        return try {
            val text = value as? String ?: return "Tanggal resmi belum terverifikasi."
            val day = try { Instant.parse(text).atZone(ZoneId.of("Asia/Jakarta")).toLocalDate() }
                catch (_: Exception) { try { OffsetDateTime.parse(text).atZoneSameInstant(ZoneId.of("Asia/Jakarta")).toLocalDate() } catch (_: Exception) { LocalDate.parse(text) } }
            day.format(DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("id-ID")))
        } catch (_: Exception) { "Tanggal resmi belum terverifikasi." }
    }

    private fun renderSurvey(detail: JSONObject) {
        val previous = memory.detail
        previous?.let { old -> memory.result?.let { memory.results[surveyKey(old)] = it } }
        memory.result = memory.results[surveyKey(detail)]
        if (previous != null && (previous.opt("id") != detail.opt("id") || previous.opt("version_id") != detail.opt("version_id") ||
                previous.optJSONObject("schema")?.toString() != detail.optJSONObject("schema")?.toString())) memory.answers = JSONObject()
        memory.detail = JSONObject(detail.toString())
        heading(); bindings.clear(); formReady = false
        if (batches.size > 1) body.addView(NativeUi.button(this, "Pilih batch survei", false) {
            if (!memory.sending) AlertDialog.Builder(this).setTitle("Pilih batch survei")
                .setItems(batches.map(::label).toTypedArray()) { _, index ->
                    val holder = NativeUi.column(this)
                    heading(); body.addView(holder); showRow(batches[index], holder)
                }.setNegativeButton("Batal", null).show()
        })
        val schema = detail.optJSONObject("schema") ?: run { message("Schema resmi belum terverifikasi; pengiriman diblokir."); return }
        val parsed = SurveySchemaPolicy(schema); policy = parsed
        message("Formulir native. Jawaban hanya berada di memori sampai Anda mengirim secara eksplisit.")
        if (parsed.issues.isNotEmpty()) {
            card("Formulir belum didukung native", parsed.issues.joinToString("\n"))
            message("Seluruh pengiriman diblokir. Tidak ada jawaban parsial atau halaman web pengganti.")
            return
        }
        schema.optString("title").takeIf { it.isNotEmpty() }?.let { card(it, schema.optString("description")) }
        renderChildren(parsed.schema, body, parsed)
        status = NativeUi.text(this, memory.result?.message.orEmpty(), 15, NativeUi.DANGER).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        body.addView(status)
        body.addView(NativeUi.button(this, "Muat ulang status", false) { reload() })
        if (!memory.sending && memory.result?.status !in setOf("COMPLETED", "UNCERTAIN", "SENDING")) {
            body.addView(NativeUi.button(this, "Kirim jawaban") { confirm(parsed) })
        }
        formReady = true; updateConditions(parsed)
    }
    private fun renderChildren(node: JSONObject, parent: LinearLayout, parsed: SurveySchemaPolicy) {
        val pages = node.optJSONArray("pages")
        val elements = pages ?: node.optJSONArray("elements") ?: node.optJSONArray("questions") ?: return
        for (i in 0 until elements.length()) {
            val child = elements.getJSONObject(i)
            if (pages != null || child.opt("type") == "panel") {
                val container = NativeUi.card(this)
                child.optString("title").takeIf { it.isNotEmpty() }?.let { container.addView(NativeUi.text(this, it, 18, bold = true)) }
                child.optString("description").takeIf { it.isNotEmpty() }?.let { container.addView(NativeUi.text(this, it, 14)) }
                parent.addView(container)
                renderChildren(child, container, parsed)
                // Containers are structural; question visibility/enabled includes every ancestor.
            } else renderQuestion(child, parent, parsed)
        }
    }
    private fun renderQuestion(node: JSONObject, parent: LinearLayout, parsed: SurveySchemaPolicy) {
        val name = node.getString("name"); val label = node.optString("title", name)
        val box = NativeUi.card(this).apply { tag = "question:$name" }
        val title = NativeUi.text(this, label + if (node.opt("isRequired") == true) " *" else "", 16, bold = true).apply { id = View.generateViewId() }
        box.addView(title)
        node.optString("description").takeIf { it.isNotEmpty() }?.let { box.addView(NativeUi.text(this, it, 14)) }
        val controls = mutableListOf<View>()
        fun changed(value: Any?) {
            if (value == null || value == "" || value is JSONArray && value.length() == 0) memory.answers.remove(name) else memory.answers.put(name, value)
            if (formReady) updateConditions(parsed)
        }
        when (node.getString("type")) {
            "text", "comment" -> {
                val editor = EditText(this).apply {
                    tag = "answer:$name"; contentDescription = label; title.labelFor = View.generateViewId().also { id = it }
                    setSingleLine(node.getString("type") == "text")
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or if (node.getString("type") == "comment") android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
                    hint = node.optString("placeholder")
                    setText(memory.answers.opt(name) as? String ?: "")
                    addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed(s?.toString().orEmpty()) }
                        override fun afterTextChanged(s: Editable?) = Unit
                    })
                }
                controls += editor; box.addView(editor)
            }
            "radiogroup", "rating", "boolean" -> {
                val choices: List<Pair<Any, String>> = when (node.getString("type")) {
                    "rating" -> parsed.ratingChoices(node)
                    "boolean" -> listOf(true to node.optString("labelTrue", "Ya"), false to node.optString("labelFalse", "Tidak"))
                    else -> parsed.choices(node)
                }
                val group = RadioGroup(this)
                choices.forEach { (value, text) ->
                    val radio = RadioButton(this).apply { id = View.generateViewId(); this.text = text; tag = "answer:$name:$value"; minHeight = dp(48) }
                    group.addView(radio); controls += radio
                    if (memory.answers.has(name) && parsed.sameValue(memory.answers.opt(name), value)) radio.isChecked = true
                    radio.setOnClickListener { changed(value) }
                }
                box.addView(group)
            }
            "dropdown" -> {
                val choices = parsed.choices(node)
                val spinner = Spinner(this).apply {
                    contentDescription = label; tag = "answer:$name"
                    adapter = ArrayAdapter(this@SurveyActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Pilih jawaban") + choices.map { it.second })
                    val initial = choices.indexOfFirst { memory.answers.has(name) && parsed.sameValue(it.first, memory.answers.opt(name)) } + 1
                    setSelection(initial)
                    var restoring = true
                    onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                            if (restoring && position == 0 && initial > 0) { setSelection(initial); return }
                            restoring = false; changed(choices.getOrNull(position - 1)?.first)
                        }
                    }
                }
                controls += spinner; box.addView(spinner)
            }
            "checkbox" -> {
                val choices = parsed.choices(node)
                val checked = mutableListOf<Pair<CheckBox, Any>>()
                choices.forEach { (value, text) ->
                    val control = CheckBox(this).apply {
                        this.text = text; tag = "answer:$name:$value"; minHeight = dp(48)
                        val existing = memory.answers.optJSONArray(name)
                        isChecked = existing != null && (0 until existing.length()).any { parsed.sameValue(existing.opt(it), value) }
                    }
                    checked += control to value; controls += control; box.addView(control)
                    control.setOnCheckedChangeListener { _, _ -> changed(JSONArray(checked.filter { it.first.isChecked }.map { it.second })) }
                }
            }
        }
        bindings += Triple(name, box, controls)
        parent.addView(box); parent.addView(NativeUi.space(this, 12))
    }
    private fun updateConditions(parsed: SurveySchemaPolicy) {
        bindings.forEach { (name, box, controls) ->
            box.visibility = if (parsed.active(name, memory.answers)) View.VISIBLE else View.GONE
            controls.forEach { it.isEnabled = parsed.editable(name, memory.answers) && !memory.sending }
        }
    }
    private fun confirm(parsed: SurveySchemaPolicy) {
        if (memory.sending) return
        val errors = parsed.validate(memory.answers)
        if (errors.isNotEmpty()) { status?.text = errors.joinToString("\n"); return }
        AlertDialog.Builder(this).setTitle("Kirim jawaban survei?")
            .setMessage("Jawaban tidak dapat diubah setelah selesai. Kirim sekarang?")
            .setNegativeButton("Batal", null).setPositiveButton("Kirim") { _, _ -> send() }.show()
    }
    private fun send() {
        if (memory.sending) return
        val repository = memory.repository ?: run { status?.text = "Login resmi diperlukan. Muat ulang formulir."; return }
        val answers = JSONObject(memory.answers.toString())
        val retained = memory
        val key = memory.detail?.let(::surveyKey) ?: return
        memory.sending = true; status?.text = "Mengirim; jangan kirim ulang."
        policy?.let(::updateConditions)
        writer.execute {
            val result = repository.submit(answers, true)
            retained.result = result; retained.results[key] = result; retained.sending = false
            runOnUiThread {
                if (alive && memory === retained) {
                    if (retained.sessionVersion != AppState(this).sessionVersion || retained.credentials != SessionVault(this).credentials()) { reload(); return@runOnUiThread }
                    if (result.status == "COMPLETED") { memory.answers = JSONObject(); memory.detail = null; reload() }
                    else memory.detail?.let(::renderSurvey)
                }
            }
        }
    }
    private fun surveyKey(detail: JSONObject) = JSONArray().put(detail.get("id")).toString()
}

package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal

/** Deliberately closed SurveyJS subset, not a replacement for the complete 2.5.36 engine. */
class SurveySchemaPolicy(schema: JSONObject) {
    internal val schema = JSONObject(schema.toString())
    val issues = mutableListOf<String>()
    internal val questions = linkedMapOf<String, JSONObject>()
    private val ancestors = mutableMapOf<String, List<JSONObject>>()
    private val names = hashSetOf<String>()
    private val conditions = mutableListOf<Pair<JSONObject, String>>()
    private val common = setOf("type", "name", "title", "description", "visible", "visibleIf", "readOnly", "enableIf")
    private val questionKeys = common + setOf("isRequired", "requiredIf", "requiredErrorText")
    private val types = setOf("text", "comment", "radiogroup", "dropdown", "checkbox", "rating", "boolean")

    init {
        try {
            keys(this.schema, setOf("title", "description", "locale", "pages", "elements", "questions"), "survei")
            strings(this.schema, "title", "description", "locale")
            children(this.schema, emptyList(), root = true)
            for ((node, key) in conditions) {
                val expression = node.opt(key) as? String
                val match = expression?.let { condition.matchEntire(it) }
                val ref = match?.groupValues?.get(1)?.let(questions::get)
                if (match == null || literal(match.groupValues[3]) !is Boolean || ref == null ||
                    ref === node || !unconditional(ref) || ancestors[ref.optString("name")].orEmpty().any { !unconditional(it) } ||
                    ref.optString("type") != "boolean") issue("Kondisi $key tidak didukung: ${node.optString("name", "survei")}")
            }
        } catch (_: Exception) { issue("Struktur schema tidak dapat diverifikasi.") }
    }
    private fun issue(text: String) { if (text !in issues) issues += text }
    private fun keys(node: JSONObject, allowed: Set<String>, label: String) {
        node.keys().forEach { if (it !in allowed) issue("Aturan '$it' pada $label belum didukung native.") }
    }
    private fun strings(node: JSONObject, vararg fields: String) {
        fields.forEach { if (node.has(it) && node.opt(it) !is String) issue("$it harus berupa teks biasa.") }
    }
    private fun children(node: JSONObject, parents: List<JSONObject>, root: Boolean = false) {
        val fields = listOf("pages", "elements", "questions").filter(node::has)
        if (fields.size != 1 || (!root && fields.singleOrNull() == "pages")) { issue("Gunakan satu struktur pages/elements/questions."); return }
        val field = fields.single()
        val array = node.opt(field) as? JSONArray ?: run { issue("$field harus berupa array."); return }
        for (i in 0 until array.length()) {
            val item = array.opt(i) as? JSONObject
            if (item == null) { issue("Elemen harus berupa objek."); continue }
            if (field == "pages") node(item, parents, container = true, page = true)
            else node(item, parents, container = item.opt("type") == "panel")
        }
    }
    private fun node(node: JSONObject, parents: List<JSONObject>, container: Boolean, page: Boolean = false) {
        val type = if (page) "page" else node.opt("type") as? String ?: ""
        val allowed = when {
            container -> (if (page) common - "type" - "readOnly" else common) + setOf("elements", "questions")
            type in setOf("text", "comment") -> questionKeys + setOf("placeholder", "maxLength", "minLength") + if (type == "text") setOf("inputType") else emptySet()
            type in setOf("radiogroup", "dropdown", "checkbox") -> questionKeys + setOf("choices") + if (type == "checkbox") setOf("minSelectedChoices", "maxSelectedChoices") else emptySet()
            type == "rating" -> questionKeys + setOf("rateMin", "rateMax", "rateStep", "rateValues")
            type == "boolean" -> questionKeys + setOf("labelTrue", "labelFalse")
            else -> { issue("Tipe '$type' belum didukung native."); emptySet() }
        }
        keys(node, allowed, node.optString("name", type))
        strings(node, "title", "description", "name", "placeholder", "requiredErrorText", "labelTrue", "labelFalse")
        if (node.has("name")) {
            val name = node.opt("name") as? String
            if (name.isNullOrBlank() || name.length > 256 || !names.add(name)) issue("Nama elemen kosong atau duplikat.")
        } else if (!container) issue("Nama pertanyaan wajib tersedia.")
        for (key in listOf("visible", "readOnly", "isRequired")) if (node.has(key) && node.opt(key) !is Boolean) issue("$key harus boolean.")
        for (key in listOf("visibleIf", "enableIf", "requiredIf")) if (node.has(key)) conditions += node to key
        if (container) { children(node, parents + node); return }
        val name = node.optString("name")
        questions[name] = node; ancestors[name] = parents
        if (type !in types) return
        if (node.has("inputType") && node.opt("inputType") != "text") issue("inputType selain text belum didukung.")
        for (key in listOf("maxLength", "minLength", "minSelectedChoices", "maxSelectedChoices")) {
            if (node.has(key) && integer(node.opt(key))?.let { it >= 0 } != true) issue("Batas $key tidak valid.")
        }
        for ((lo, hi) in listOf("minLength" to "maxLength", "minSelectedChoices" to "maxSelectedChoices")) {
            if (node.has(lo) && node.has(hi) && (integer(node.opt(lo)) ?: 0) > (integer(node.opt(hi)) ?: 0)) issue("Batas $lo/$hi terbalik.")
        }
        if (type in setOf("radiogroup", "dropdown", "checkbox")) choices(node, "choices")
        if (type == "rating") {
            if (node.has("rateValues")) {
                if (listOf("rateMin", "rateMax", "rateStep").any(node::has)) issue("rateValues bercampur batas rating belum didukung.")
                choices(node, "rateValues")
            } else {
                val min = integer(node.opt("rateMin") ?: 1)
                val max = integer(node.opt("rateMax") ?: 5)
                val step = integer(node.opt("rateStep") ?: 1)
                if (min == null || max == null || step == null || step < 1 || max < min || max.toLong() - min > 100) issue("Batas rating belum didukung.")
            }
        }
    }
    internal fun choices(node: JSONObject, key: String = "choices"): List<Pair<Any, String>> {
        val data = node.opt(key) as? JSONArray ?: run { issue("$key harus berupa array."); return emptyList() }
        val seen = hashSetOf<String>()
        val result = mutableListOf<Pair<Any, String>>()
        for (i in 0 until data.length()) {
            val raw = data.opt(i)
            val value: Any?; val text: Any?
            if (raw is JSONObject) {
                keys(raw, setOf("value", "text"), "pilihan")
                value = raw.opt("value"); text = raw.opt("text") ?: value?.toString()
            } else { value = raw; text = raw?.toString() }
            if (!scalar(value) || text !is String || !seen.add(token(value))) issue("Nilai pilihan tidak valid atau duplikat.")
            else result += value!! to text
        }
        if (result.isEmpty()) issue("Pilihan kosong belum didukung.")
        return result
    }
    internal fun ratingChoices(node: JSONObject): List<Pair<Any, String>> = if (node.has("rateValues")) choices(node, "rateValues") else {
        val min = node.optInt("rateMin", 1); val max = node.optInt("rateMax", 5); val step = node.optInt("rateStep", 1)
        if (step < 1 || max < min || max.toLong() - min > 100) emptyList() else (min..max step step).map { it to it.toString() }
    }
    private fun unconditional(node: JSONObject) = node.opt("visible") != false && node.opt("readOnly") != true && !node.has("visibleIf") && !node.has("enableIf")
    internal fun visible(node: JSONObject, data: JSONObject): Boolean = node.opt("visible") != false && test(node, "visibleIf", data, true)
    internal fun enabled(node: JSONObject, data: JSONObject): Boolean = node.opt("readOnly") != true && test(node, "enableIf", data, true)
    internal fun active(name: String, data: JSONObject) = (ancestors[name].orEmpty() + listOfNotNull(questions[name])).all { visible(it, data) }
    internal fun editable(name: String, data: JSONObject) = (ancestors[name].orEmpty() + listOfNotNull(questions[name])).all { enabled(it, data) }
    private fun test(node: JSONObject, key: String, data: JSONObject, default: Boolean): Boolean {
        if (!node.has(key)) return default
        val match = condition.matchEntire(node.optString(key)) ?: return false
        val expected = literal(match.groupValues[3]) ?: return false
        val actual = data.opt(match.groupValues[1])
        // SurveyJS considers absent data empty, never false/zero.
        val equal = actual != null && actual != JSONObject.NULL && token(actual) == token(expected)
        return if (match.groupValues[2] == "=") equal else !equal
    }
    fun answers(data: JSONObject): JSONObject = JSONObject().also { output ->
        questions.forEach { (name, _) -> if (data.has(name) && active(name, data)) output.put(name, data.get(name)) }
    }
    fun validate(data: JSONObject): List<String> {
        if (issues.isNotEmpty()) return issues.toList()
        val errors = mutableListOf<String>()
        data.keys().forEach { if (it !in questions) errors += "Jawaban '$it' tidak dikenal." }
        questions.forEach { (name, node) ->
            if (!active(name, data)) return@forEach
            val value = data.opt(name)
            val empty = value == null || value == JSONObject.NULL || value == "" || (value is JSONArray && value.length() == 0)
            val label = node.optString("title", name)
            if (!empty && !editable(name, data)) { errors += "$label: pertanyaan baca-saja."; return@forEach }
            if (empty) {
                if (node.opt("isRequired") == true || test(node, "requiredIf", data, false)) errors += node.optString("requiredErrorText", "$label wajib diisi.")
                return@forEach
            }
            val valid = when (node.optString("type")) {
                "text", "comment" -> value is String && value.length >= node.optInt("minLength", 0) && (node.optInt("maxLength", 0) == 0 || value.length <= node.optInt("maxLength"))
                "boolean" -> value is Boolean
                "radiogroup", "dropdown" -> choices(node).any { token(it.first) == token(value) }
                "rating" -> ratingChoices(node).any { token(it.first) == token(value) }
                "checkbox" -> if (value !is JSONArray) false else {
                    val values = (0 until value.length()).map { token(value.opt(it)) }
                    values.distinct().size == values.size && values.all { v -> choices(node).any { token(it.first) == v } } &&
                        values.size >= node.optInt("minSelectedChoices", 0) && (node.optInt("maxSelectedChoices", 0) == 0 || values.size <= node.optInt("maxSelectedChoices"))
                }
                else -> false
            }
            if (!valid) errors += "$label: jawaban atau batas nilai tidak valid."
        }
        return errors
    }
    private fun integer(value: Any?): Int? = (value as? Number)?.toString()?.toBigDecimalOrNull()?.let { try { it.intValueExact() } catch (_: ArithmeticException) { null } }
    private fun scalar(value: Any?) = value is String && value.isNotEmpty() || value is Boolean || value is Number && value.toDouble().isFinite()
    internal fun sameValue(left: Any?, right: Any?) = token(left) == token(right)
    private fun token(value: Any?): String = when (value) {
        is Number -> "n:${try { BigDecimal(value.toString()).stripTrailingZeros().toPlainString() } catch (_: Exception) { "invalid" }}"
        is String -> "s:$value"
        is Boolean -> "b:$value"
        else -> "invalid:${value?.javaClass?.name}"
    }
    private fun literal(value: String): Any? = when {
        value == "true" -> true
        value == "false" -> false
        value.startsWith("'") && value.endsWith("'") -> value.substring(1, value.length - 1)
        else -> value.toBigDecimalOrNull()
    }
    companion object {
        // ponytail: boolean equality only; block coercion, functions, compound/cyclic dependencies pending verified engine parity.
        private val condition = Regex("\\s*\\{([^{}]+)\\}\\s*(=)\\s*(true|false)\\s*")
    }
}

package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID

/** Local, unencrypted interchange. Never accepts a store root or authorization. */
object TemplateBackup {
    const val MAX_BYTES = 1_048_576
    private val fields = setOf("id", "name", "activity", "lesson", "obstacles")

    fun encode(templates: List<ReportTemplate>): ByteArray {
        validate(templates)
        val items = JSONArray()
        templates.forEach {
            val item = JSONObject().put("id", it.id).put("name", it.name)
                .put("activity", it.activity).put("lesson", it.lesson).put("obstacles", it.obstacles)
            // Optional key, written only when used, so backups without weekdays stay readable by 0.7.x.
            if (it.weekdays.isNotEmpty()) item.put("weekdays", AutoSubmitPolicy.weekdayCodes(it.weekdays))
            it.leaveReason?.let { reason -> item.put("leaveReason", reason) }
            items.put(item)
        }
        return JSONObject().put("schema", 1).put("templates", items).toString().toByteArray(Charsets.UTF_8)
            .also { require(it.size <= MAX_BYTES) { "Berkas melebihi 1 MiB." } }
    }

    fun read(input: InputStream): List<ReportTemplate> {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, MAX_BYTES + 1 - output.size()))
            if (count < 0) break
            require(count > 0) { "Berkas tidak dapat dibaca." }
            output.write(buffer, 0, count)
            require(output.size() <= MAX_BYTES) { "Berkas melebihi 1 MiB." }
        }
        return decode(output.toByteArray())
    }

    fun decode(bytes: ByteArray): List<ReportTemplate> {
        require(bytes.isNotEmpty() && bytes.size <= MAX_BYTES) { "Ukuran berkas tidak valid." }
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        val root = Parser(text).parse() as? Map<*, *> ?: error("Format backup tidak valid.")
        require(root.keys == setOf("schema", "templates") && root["schema"] == 1) { "Skema backup tidak dikenal." }
        val items = root["templates"] as? List<*> ?: error("Daftar template tidak valid.")
        require(items.size <= 20) { "Maksimal 20 template." }
        val templates = items.map { value ->
            val item = value as? Map<*, *> ?: error("Template tidak valid.")
            require((item.keys - "weekdays" - "leaveReason" == fields) && item.values.all { it is String }) { "Kolom template tidak valid." }
            val weekdays = AutoSubmitPolicy.parseWeekdays(item["weekdays"] as? String ?: "") ?: error("Hari template tidak valid.")
            ReportTemplate(item["id"] as String, item["name"] as String, item["activity"] as String,
                item["lesson"] as String, item["obstacles"] as String, weekdays, item["leaveReason"] as? String)
        }
        validate(templates)
        require(templates.map { it.id }.toSet().size == templates.size) { "ID template duplikat." }
        return templates
    }

    fun merge(existing: List<ReportTemplate>, incoming: List<ReportTemplate>): List<ReportTemplate> {
        validate(existing)
        validate(incoming)
        require(existing.size + incoming.size <= 20) { "Gabungan melebihi 20 template; tidak ada yang diimpor." }
        val ids = existing.map { it.id }.toMutableSet()
        return existing + incoming.map { template ->
            var id = template.id
            while (!ids.add(id)) id = UUID.randomUUID().toString()
            template.copy(id = id)
        }
    }

    private fun validate(items: List<ReportTemplate>) {
        require(items.size <= 20 && items.all {
            AutoSubmitPolicy.validUuid(it.id) && it.name.length <= 80 && it.name.isNotBlank() &&
                AutoSubmitPolicy.validTemplateFields(it) && listOf(it.activity, it.lesson, it.obstacles).all { field -> field.length <= 5000 }
        }) { "Template tidak valid: nama 1–80, isian 100–5000 karakter." }
    }

    // Strict bounded JSON grammar: Android JSONTokener otherwise accepts comments/single quotes.
    private class Parser(private val text: String) {
        private var at = 0
        private fun space() { while (at < text.length && text[at] in " \r\n\t") at++ }
        private fun take(c: Char): Boolean { space(); return if (at < text.length && text[at] == c) { at++; true } else false }
        private fun expect(c: Char) { require(take(c)) { "JSON tidak valid." } }
        fun parse(): Any { val value = value(0); space(); require(at == text.length) { "Data tambahan ditolak." }; return value }
        private fun value(depth: Int): Any {
            space()
            require(depth <= 3 && at < text.length) { "JSON tidak valid." }
            return when (text[at]) {
                '{' -> {
                    at++
                    val map = linkedMapOf<String, Any>()
                    if (!take('}')) {
                        do { space(); val key = string(); expect(':'); require(!map.containsKey(key)) { "Kolom duplikat." }; map[key] = value(depth + 1) } while (take(','))
                        expect('}')
                    }
                    map
                }
                '[' -> {
                    at++
                    val list = arrayListOf<Any>()
                    if (!take(']')) {
                        do { require(list.size < 20) { "Maksimal 20 template." }; list += value(depth + 1) } while (take(','))
                        expect(']')
                    }
                    list
                }
                '"' -> string()
                '1' -> { at++; 1 }
                else -> error("Nilai JSON ditolak.")
            }
        }
        private fun string(): String {
            expect('"')
            val result = StringBuilder()
            while (at < text.length) {
                val c = text[at++]
                if (c == '"') return result.toString().also {
                    var i = 0
                    while (i < it.length) {
                        val ch = it[i++]
                        if (ch.isHighSurrogate()) require(i < it.length && it[i++].isLowSurrogate()) { "Unicode tidak valid." }
                        else require(!ch.isLowSurrogate()) { "Unicode tidak valid." }
                    }
                }
                require(c >= ' ') { "Karakter kontrol ditolak." }
                if (c != '\\') result.append(c) else {
                    require(at < text.length)
                    result.append(when (val escaped = text[at++]) {
                        '"', '\\', '/' -> escaped
                        'b' -> '\b'; 'f' -> '\u000c'; 'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'
                        'u' -> {
                            require(at + 4 <= text.length)
                            val hex = text.substring(at, at + 4)
                            require(hex.all { it in "0123456789abcdefABCDEF" })
                            at += 4
                            hex.toInt(16).toChar()
                        }
                        else -> error("Escape JSON tidak valid.")
                    })
                }
                require(result.length <= 5000) { "Isian terlalu panjang." }
            }
            error("String JSON tidak selesai.")
        }
    }
}

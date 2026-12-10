package dev.kalane.maganghub

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Base64
import java.util.Locale
import org.json.JSONObject

/** Exact participant-only published manual. No credentials, API, remote URLs or account state. */
class ParticipantGuide(json: String) {
    data class Topic(val id: String, val title: String, val group: String, val content: String)
    data class Hit(val topic: Topic, val excerpt: String, val score: Int)
    private val document = JSONObject(json)
    val version: String = document.getString("version")
    val markdown: String = document.getString("markdown")
    val topics: List<Topic>

    init {
        require(document.getString("role") == "participant") { "Panduan bukan untuk Peserta." }
        require(sha256(markdown.toByteArray(Charsets.UTF_8)) == document.getJSONObject("source").getString("markdown_sha256")) {
            "Isi panduan tidak cocok dengan sumber publik."
        }
        require(markdown.startsWith("# Panduan Peserta\n") && !Regex("(?m)^# Panduan (Mentor|Operator|Supervisi|PPK)").containsMatchIn(markdown))
        val result = mutableListOf<Topic>()
        var id = "pengantar"
        var title = "Mulai di sini"
        var group = ""
        var parent = ""
        var content = StringBuilder()
        val used = mutableSetOf(id)
        fun flush() { if (content.isNotBlank()) result += Topic(id, title, group, content.toString()) }
        for (line in markdown.replace("\r", "").split('\n')) {
            val heading = Regex("^(#{2,3})\\s+(.+)$").matchEntire(line)
            if (heading == null) { content.append(line).append('\n'); continue }
            flush()
            title = heading.groupValues[2].replace(Regex("^\\d+\\.\\s*"), "")
            group = if (heading.groupValues[1] == "##") "" else parent
            val slug = Normalizer.normalize(listOf(group, title).filter { it.isNotEmpty() }.joinToString(" ").lowercase(Locale.ROOT), Normalizer.Form.NFD)
                .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "topik" }
            id = slug
            var suffix = 2
            while (!used.add(id)) id = "$slug-${suffix++}"
            if (heading.groupValues[1] == "##") parent = title
            content = StringBuilder("## $title\n")
        }
        flush()
        require(result.isNotEmpty()) { "Panduan kosong." }
        topics = result
    }

    fun search(query: String): List<Hit> {
        val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct()
        if (words.isEmpty()) return emptyList()
        val phrase = words.joinToString(" ")
        return topics.mapNotNull { topic ->
            val body = plainText(topic.content)
            val heading = "${topic.group} ${topic.title}".lowercase(Locale.ROOT)
            val lower = body.lowercase(Locale.ROOT)
            if (words.any { it !in "$heading $lower" }) return@mapNotNull null
            val match = lower.indexOf(phrase).takeIf { it >= 0 } ?: words.map { lower.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
            var start = (match - 65).coerceAtLeast(0)
            if (start > 0) start = body.lastIndexOf(' ', start).let { if (it >= 0) it + 1 else start }
            var end = maxOf(start + 210, match + phrase.length).coerceAtMost(body.length)
            if (end < body.length) end = body.indexOf(' ', end).takeIf { it >= 0 } ?: body.length
            Hit(topic, (if (start > 0) "…" else "") + body.substring(start, end) + (if (end < body.length) "…" else ""),
                (if (phrase in heading) 4 else 0) + (if (phrase in lower) 2 else 0))
        }.sortedByDescending { it.score }
    }

    fun imageBytes(path: String): ByteArray {
        val name = path.removePrefix("../../public/user-manual/assets/").removePrefix("./assets/").removePrefix("/user-manual/assets/")
        require(Regex("[a-z0-9-]+\\.png").matches(name)) { "Gambar panduan tidak diizinkan." }
        val image = document.getJSONObject("images").getJSONObject(name)
        require(image.getString("url") == "$ORIGIN/user-manual/assets/$name")
        return decode(image, 2_000_000).also { require(it.take(8).toByteArray().contentEquals(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))) }
    }

    fun pdfBytes(): ByteArray {
        val pdf = document.getJSONObject("pdf")
        require(pdf.getString("url") == PDF_URL) { "PDF panduan tidak diizinkan." }
        return decode(pdf, 5_000_000).also { require(it.take(5).toByteArray().toString(Charsets.US_ASCII) == "%PDF-") }
    }

    private fun decode(record: JSONObject, limit: Int): ByteArray {
        val encoded = record.getString("base64")
        require(encoded.length <= ((limit + 2) / 3) * 4)
        return Base64.getDecoder().decode(encoded).also {
            require(it.size <= limit && sha256(it) == record.getString("sha256")) { "Berkas panduan rusak." }
        }
    }

    companion object {
        const val ORIGIN = "https://monev.maganghub.kemnaker.go.id"
        const val PDF_URL = "$ORIGIN/user-manual/pdf/panduan-peserta.pdf"
        fun plainText(markdown: String): String = markdown
            .replace(Regex("!\\[[^]]*]\\([^)]+\\)"), "")
            .replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("(?m)^#{1,3}\\s+.*$"), "")
            .replace(Regex("[*`]|(?m)^\\s*(?:\\d+\\.|-)\\s+"), "")
            .replace(Regex("\\s+"), " ").trim()
        private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

package dev.kalane.maganghub

/** Display remote rich text as inert native text, never executable HTML or navigation. */
internal object OfficialText {
    fun plain(raw: String): String = raw.replace(SCRIPT_STYLE, " ").replace(COMMENT, " ")
        .replace(BLOCK, " ").replace(TAG, "").replace(ENTITY) { match ->
            val entity = match.value.drop(1).dropLast(1).lowercase(java.util.Locale.ROOT)
            when (entity) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                "nbsp" -> " "
                else -> {
                    val code = if (entity.startsWith("#x")) entity.drop(2).toIntOrNull(16) else entity.drop(1).toIntOrNull()
                    if (code == null || code !in 1..0x10ffff || code in 0xd800..0xdfff) " "
                    else String(Character.toChars(code))
                }
            }
        }.replace(SPACE, " ").trim()

    val SCRIPT_STYLE = Regex("""<(script|style)\b[^>]*>.*?(?:</\1\s*>|$)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    val BLOCK = Regex("""</?(?:p|div|li|br|hr|h[1-6]|tr|td|section|article)\b[^>]*>""", RegexOption.IGNORE_CASE)
    val TAG = Regex("<[^>]*>")
    val ENTITY = Regex("&(?:amp|lt|gt|quot|apos|nbsp|#[0-9]{1,7}|#x[0-9a-f]{1,6});", RegexOption.IGNORE_CASE)
    val SPACE = Regex("""[\s\p{Cc}\p{Cf}\u00a0]+""")
}

package com.lattice.core.data.daylio

private val LINE_BREAK = Regex("""<br\s*/?>|</(p|div|li|h[1-6])\s*>""", RegexOption.IGNORE_CASE)
private val TAG = Regex("""<[^>]*>""")
private val ENTITY = Regex("""&(#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z]+);""")
private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")
private val NOT_NAME = Regex("""[^\p{L}\p{Nd}_]+""")
private val RANGE = Regex("""^(\d+)\s*-\s*(\d+)\s*hours?$""", RegexOption.IGNORE_CASE)
private val PLUS = Regex("""^(\d+)\+\s*hours?$""", RegexOption.IGNORE_CASE)

/**
 * Daylio stores rich notes as HTML. Line breaks and block ends become new lines, every other tag
 * is dropped, entities are decoded, each line is trimmed at its end, and blank lines at the start
 * and end go.
 */
fun daylioNoteToPlain(html: String): String {
    val text = html.replace(LINE_BREAK, "\n").replace(TAG, "").replace(ENTITY) { decodeEntity(it.groupValues[1]) ?: it.value }
    return text.lines().joinToString("\n") { it.trimEnd() }.trim('\n', ' ', '\t', '\r')
}

private fun decodeEntity(body: String): String? = when {
    body.startsWith("#x") || body.startsWith("#X") -> body.drop(2).toIntOrNull(16)?.let(::codePoint)
    body.startsWith("#") -> body.drop(1).toIntOrNull()?.let(::codePoint)
    else -> NAMED[body.lowercase()]
}

private fun codePoint(cp: Int): String? {
    if (cp < 0 || cp > 0x10FFFF || cp in 0xD800..0xDFFF) return null
    if (cp < 0x10000) return cp.toChar().toString()
    val v = cp - 0x10000
    return charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString()
}

/**
 * A name the token parser can match after a sigil: lowercase, each run of characters other than
 * letters, digits or `_` replaced by `_`, `_` trimmed from both ends; `"activity"` when nothing is left.
 */
fun tokenName(name: String): String =
    name.lowercase().replace(NOT_NAME, "_").trim('_').ifEmpty { "activity" }

/** Hours for a Daylio sleep-range name: the middle of `N-M hours`, or N for `N+ hours`; else null. */
fun sleepHours(name: String): Double? {
    val s = name.trim()
    RANGE.matchEntire(s)?.let { m ->
        val (a, b) = m.destructured
        return (a.toDouble() + b.toDouble()) / 2
    }
    return PLUS.matchEntire(s)?.groupValues?.get(1)?.toDouble()
}

/** The imported check-in's note: the title line, the plain note, then a line of tokens. Empty parts are left out. */
fun importedNote(title: String?, note: String?, tokens: List<String>): String =
    listOfNotNull(
        title?.let(::daylioNoteToPlain)?.takeIf { it.isNotBlank() },
        note?.let(::daylioNoteToPlain)?.takeIf { it.isNotBlank() },
        tokens.joinToString(" ").takeIf { it.isNotEmpty() },
    ).joinToString("\n")

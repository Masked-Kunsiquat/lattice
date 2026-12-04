package com.lattice.core.data.tokens

data class TrackerToken(val tag: String, val value: Double?)

data class ParsedTokens(
    val people: Set<String>,
    val trackers: List<TrackerToken>,
    val contexts: Set<String>,
    val places: Set<String>,
)

object TokenParser {
    fun parse(text: String): ParsedTokens {
        val people = linkedSetOf<String>()
        val trackers = mutableListOf<TrackerToken>()
        val contexts = linkedSetOf<String>()
        val places = linkedSetOf<String>()
        scanTokens(text) { sigil, name, value ->
            when (sigil) {
                '@' -> people += name
                '#' -> trackers += TrackerToken(name, value)
                '+' -> contexts += name
                '~' -> places += name
            }
        }
        return ParsedTokens(people, trackers, contexts, places)
    }

    private const val OPENERS = "([{\"'"

    private fun isNameChar(c: Char) = c.isLetterOrDigit() || c == '_'

    /** Single left-to-right scan; emits (sigil, lowercase name, tracker value) per token. */
    private fun scanTokens(text: String, emit: (Char, String, Double?) -> Unit) {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val isSigil = c == '@' || c == '#' || c == '+' || c == '~'
            val startOk = i == 0 || text[i - 1].isWhitespace() || text[i - 1] in OPENERS
            if (!isSigil || !startOk) {
                i++
                continue
            }
            var end = i + 1
            while (end < text.length && isNameChar(text[end])) end++
            if (end == i + 1) {
                i++
                continue
            }
            val name = text.substring(i + 1, end).lowercase()
            var value: Double? = null
            var next = end
            if (c == '#' && end < text.length && text[end] == '(') {
                val close = text.indexOf(')', end + 1)
                if (close != -1) {
                    value = text.substring(end + 1, close).trim().replace(',', '.').toDoubleOrNull()
                    next = close + 1
                }
            }
            emit(c, name, value)
            i = next
        }
    }
}

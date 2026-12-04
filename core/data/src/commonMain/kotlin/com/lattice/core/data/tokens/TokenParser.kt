package com.lattice.core.data.tokens

data class TrackerToken(val tag: String, val value: Double?)

data class ParsedTokens(
    val people: Set<String>,
    val trackers: List<TrackerToken>,
    val contexts: Set<String>,
    val places: Set<String>,
)

enum class TokenKind { PERSON, TRACKER, CONTEXT, PLACE }

/** A token's character range in the source text; [endExclusive] includes a consumed `(value)` group. */
data class TokenSpan(val start: Int, val endExclusive: Int, val kind: TokenKind)

object TokenParser {
    /** Every token in [text], in order, with its range. [parse] is built on the same scan. */
    fun scan(text: String): List<TokenSpan> {
        val spans = mutableListOf<TokenSpan>()
        scanTokens(text) { sigil, _, _, start, end -> spans += TokenSpan(start, end, kindOf(sigil)) }
        return spans
    }

    private fun kindOf(sigil: Char): TokenKind = when (sigil) {
        '@' -> TokenKind.PERSON
        '#' -> TokenKind.TRACKER
        '+' -> TokenKind.CONTEXT
        else -> TokenKind.PLACE
    }

    fun parse(text: String): ParsedTokens {
        val people = linkedSetOf<String>()
        val trackers = mutableListOf<TrackerToken>()
        val contexts = linkedSetOf<String>()
        val places = linkedSetOf<String>()
        scanTokens(text) { sigil, name, value, _, _ ->
            when (sigil) {
                '@' -> people += name
                '#' -> trackers += TrackerToken(name, value)
                '+' -> contexts += name
                '~' -> places += name
            }
        }
        return ParsedTokens(people, trackers, contexts, places)
    }

    private const val SIGILS = "@#+~"
    private const val OPENERS = "([{\"'"

    private fun isNameChar(c: Char) = c.isLetterOrDigit() || c == '_'

    private fun isValueChar(c: Char) = c in '0'..'9' || c == '.' || c == ',' || c == '-' || c == ' '

    /** Strict `-?digits([.,]digits)?`; a comma decimal allows at most 2 fractional digits. Finite only. */
    private fun parseValue(raw: String): Double? {
        val s = raw.trim()
        var i = if (s.startsWith('-')) 1 else 0
        val intStart = i
        while (i < s.length && s[i] in '0'..'9') i++
        if (i == intStart) return null
        if (i < s.length) {
            val sep = s[i]
            if (sep != '.' && sep != ',') return null
            val fracStart = i + 1
            var j = fracStart
            while (j < s.length && s[j] in '0'..'9') j++
            if (j != s.length || j == fracStart) return null
            if (sep == ',' && j - fracStart > 2) return null
        }
        val d = s.replace(',', '.').toDoubleOrNull() ?: return null
        return if (d.isFinite()) d else null
    }

    /**
     * Single left-to-right scan; emits (sigil, lowercase name, tracker value, start, endExclusive)
     * per token. endExclusive includes a consumed `(value)` group.
     */
    private fun scanTokens(text: String, emit: (Char, String, Double?, Int, Int) -> Unit) {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val startOk = i == 0 || text[i - 1].isWhitespace() || text[i - 1] in OPENERS
            if (c !in SIGILS || !startOk) {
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
                var j = end + 1
                while (j < text.length && isValueChar(text[j])) j++
                if (j < text.length && text[j] == ')') {
                    value = parseValue(text.substring(end + 1, j))
                    next = j + 1
                }
            }
            emit(c, name, value, i, next)
            i = next
        }
    }
}

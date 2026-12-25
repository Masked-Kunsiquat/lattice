package com.lattice.core.data.tokens

/** A token's place in rendered text: [range] is inclusive, into [RenderedText.text]. */
data class RenderedToken(val range: IntRange, val kind: TokenKind)

/**
 * An entry's text as the timeline shows it (#129): a person's handle as their name, other tokens
 * without their symbol. Display only: the stored text never changes. [rawToShown] gives, for each
 * raw offset (and the raw end), the rendered offset it falls at: plain text maps one to one, and
 * a token's chars map into its rendered token, never past it.
 */
class RenderedText(val text: String, val tokens: List<RenderedToken>, val rawToShown: IntArray) {
    override fun equals(other: Any?): Boolean =
        other is RenderedText && text == other.text && tokens == other.tokens && rawToShown.contentEquals(other.rawToShown)

    override fun hashCode(): Int = (text.hashCode() * 31 + tokens.hashCode()) * 31 + rawToShown.contentHashCode()

    override fun toString(): String = "RenderedText($text, $tokens)"
}

/**
 * [raw] rendered for display. [names] maps a lowercase handle to its person's name; a handle with
 * none shows as written, without its `@`. A tracker shows its tag and any value ("coffee 2").
 * A place, context or tracker name shows each `_` as a space ("market square"); a handle keeps it.
 */
fun renderTokens(raw: String, names: Map<String, String>): RenderedText {
    val out = StringBuilder()
    val tokens = mutableListOf<RenderedToken>()
    val map = IntArray(raw.length + 1)
    var at = 0
    for (span in TokenParser.scan(raw)) {
        while (at < span.start) {
            map[at] = out.length
            out.append(raw[at])
            at++
        }
        val body = raw.substring(span.start + 1, span.endExclusive)
        val shown = when (span.kind) {
            // A blank name (a hand-edited backup can carry one) shows the handle instead.
            TokenKind.PERSON -> names[body.lowercase()]?.takeIf { it.isNotBlank() } ?: body

            TokenKind.TRACKER -> {
                val open = body.indexOf('(')
                val value = if (open < 0) "" else body.substring(open + 1, body.length - 1).trim()
                val tag = spaced(if (open < 0) body else body.substring(0, open))
                if (value.isEmpty()) tag else "$tag $value"
            }

            TokenKind.CONTEXT, TokenKind.PLACE -> spaced(body)
        }
        val start = out.length
        out.append(shown)
        // The symbol maps to the token's start; each later char to its place, held inside the token
        // and never between the halves of an emoji in the name.
        // (A combining mark typed after a handle is not part of the token: it stays plain text.)
        for (k in 0 until span.endExclusive - span.start) {
            var i = (k - 1).coerceIn(0, shown.length - 1)
            if (i > 0 && shown[i].isLowSurrogate()) i--
            map[span.start + k] = start + i
        }
        tokens += RenderedToken(start until out.length, span.kind)
        at = span.endExclusive
    }
    while (at < raw.length) {
        map[at] = out.length
        out.append(raw[at])
        at++
    }
    map[raw.length] = out.length
    return RenderedText(out.toString(), tokens, map)
}

/** A token name as shown: `_` read as a space, one char for one, so offsets still line up. */
fun spaced(name: String): String = name.replace('_', ' ')

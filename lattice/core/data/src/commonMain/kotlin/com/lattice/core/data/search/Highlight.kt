package com.lattice.core.data.search

import com.lattice.core.data.tokens.RenderedToken
import com.lattice.core.data.tokens.TokenKind
import com.lattice.core.data.tokens.TokenParser
import com.lattice.core.data.tokens.renderTokens

/**
 * [text] with [ranges] (inclusive, offsets into [text]) to mark as matches. [tokens] are the
 * rendered tokens in [text] when it came from [highlightRendered] (#129), else empty.
 */
data class Highlighted(val text: String, val ranges: List<IntRange>, val tokens: List<RenderedToken> = emptyList())

/**
 * The part of [text] to show for a search for [query], with its matches marked as the index
 * matches them: each typed word marks the start of words it begins (ignoring case and accents), a
 * phrase marks its words in a row. A text longer than [window] is cut to a [window]-long excerpt:
 * from the start, or around the first match when that lies further in, with `…` where it is cut.
 */
internal fun highlight(text: String, query: String, window: Int = 160): Highlighted = excerpt(text, matchRanges(text, query), emptyList(), window)

/**
 * [highlight] on the text as the timeline shows it ([renderTokens] with [names]): matches are found
 * in [raw] as the index finds them, then mapped onto the rendered text; a match touching a token
 * marks the whole token ("noor" marks "Noor Haddad"), and an excerpt never starts inside a token.
 * [alsoNamed] is, for each handle, every name search finds its person by: "Nadia" marks a shown "Mom" too.
 */
fun highlightRendered(
    raw: String,
    query: String,
    names: Map<String, String>,
    alsoNamed: Map<String, List<String>> = emptyMap(),
    window: Int = 160,
): Highlighted {
    val r = renderTokens(raw, names)
    // Matches and tokens both run in order, so each match looks only at the tokens from where the last one stopped.
    var next = 0
    val mapped = matchRanges(raw, query).map { m ->
        var a = r.rawToShown[m.first]
        var b = maxOf(a, r.rawToShown[m.last + 1] - 1)
        while (next < r.tokens.size && r.tokens[next].range.last < a) next++
        var k = next
        while (k < r.tokens.size && r.tokens[k].range.first <= b) {
            a = minOf(a, r.tokens[k].range.first)
            b = maxOf(b, r.tokens[k].range.last)
            k++
        }
        a..b
    }
    // A person shown by a name the query touches is marked too: search found them by it (#143).
    val terms = foldedTerms(query)
    val handles = TokenParser.scan(raw).map { raw.substring(it.start + 1, it.endExclusive).lowercase() }
    val names = r.tokens.filterIndexed { i, t ->
        t.kind == TokenKind.PERSON &&
            (alsoNamed[handles[i]].orEmpty() + r.text.substring(t.range.first, t.range.last + 1))
                .any { name -> indexWords(name).let { w -> terms.any { (tw, p) -> containsTerm(w, tw, p) } } }
    }.map { it.range }
    return excerpt(r.text, merge(mapped + names), r.tokens, window)
}

/** Each match of [query] in [text], merged, inclusive. */
private fun matchRanges(text: String, query: String): List<IntRange> {
    val terms = foldedTerms(query)
    val ws = words(text)
    val folded = ws.map { it.folded }
    val found = mutableListOf<IntRange>()
    for (i in ws.indices) {
        for ((termWords, prefix) in terms) {
            if (!termFitsAt(folded, i, termWords, prefix)) continue
            val last = ws[i + termWords.lastIndex]
            // A prefix ends after its last folded char, and takes the accents that follow it.
            val end = if (prefix) {
                var e = last.ends[termWords.last().length - 1]
                while (e < last.end && isIndexDiacritic(codePointAt(text, e))) e += codePointLength(text, e)
                e
            } else {
                last.end
            }
            found += ws[i].start until end
        }
    }
    return merge(found)
}

/** [query]'s terms as folded index words, each with whether its last word is a prefix. */
private fun foldedTerms(query: String): List<Pair<List<String>, Boolean>> =
    searchTerms(query).map { t -> words(t.text).map { it.folded } to t.prefix }.filter { it.first.isNotEmpty() }

/**
 * An entry close in meaning (#73), as the timeline shows it: a text longer than [window] starts at [part], its closest part
 * (offsets into the rendered text). Nothing is marked, because it doesn't have the typed words.
 */
fun partRendered(raw: String, part: IntRange, names: Map<String, String>, window: Int = 160): Highlighted {
    val r = renderTokens(raw, names)
    if (r.text.length <= window) return Highlighted(r.text, emptyList(), r.tokens)
    // A name that changed meanwhile can leave the text shorter than the part was.
    val from = part.first.takeIf { it in r.text.indices } ?: 0
    val start = r.tokens.firstOrNull { from in it.range }?.range?.first ?: from
    return cut(r.text, emptyList(), r.tokens, start, window)
}

/** [text] cut to [window] around the first of [ranges], with [ranges] and [tokens] moved to fit. */
private fun excerpt(text: String, ranges: List<IntRange>, tokens: List<RenderedToken>, window: Int): Highlighted {
    if (text.length <= window) return Highlighted(text, ranges, tokens)

    val first = ranges.firstOrNull()
    var start = if (first == null || first.last < window - 1) 0 else (first.first - window / 3).coerceIn(0, text.length - window)
    // Never start inside a token: back to its start, or past it when that would lose the match.
    tokens.firstOrNull { start in (it.range.first + 1)..it.range.last }?.let { t ->
        start = if (first == null || first.first < t.range.first + window) t.range.first else t.range.last + 1
    }
    return cut(text, ranges, tokens, start, window)
}

/** [window] chars of [text] from [from], with `…` where it is cut, and [ranges] and [tokens] moved to fit. */
private fun cut(text: String, ranges: List<IntRange>, tokens: List<RenderedToken>, from: Int, window: Int): Highlighted {
    var start = from
    // Never cut a surrogate pair (an emoji) in half: the start steps past one, so the window holds.
    if (start > 0 && text[start].isLowSurrogate()) start++
    var end = minOf(text.length, start + window)
    if (end < text.length && text[end - 1].isHighSurrogate()) end--
    val lead = if (start > 0) "…" else ""
    val tail = if (end < text.length) "…" else ""

    // A match running past either cut is clipped to what shows.
    fun fit(list: List<IntRange>) = list.filter { it.last >= start && it.first < end }
        .map { (maxOf(it.first, start) - start + lead.length)..(minOf(it.last, end - 1) - start + lead.length) }
    val shownTokens = tokens.filter { it.range.last >= start && it.range.first < end }
        .zip(fit(tokens.map { it.range }.filter { it.last >= start && it.first < end })) { t, r -> RenderedToken(r, t.kind) }
    return Highlighted(lead + text.substring(start, end) + tail, fit(ranges), shownTokens)
}

private fun merge(ranges: List<IntRange>): List<IntRange> {
    val out = mutableListOf<IntRange>()
    for (r in ranges.sortedBy { it.first }) {
        val prev = out.lastOrNull()
        if (prev != null && r.first <= prev.last + 1) out[out.lastIndex] = prev.first..maxOf(prev.last, r.last) else out += r
    }
    return out
}

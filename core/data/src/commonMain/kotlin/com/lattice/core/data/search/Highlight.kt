package com.lattice.core.data.search

/** [text] with [ranges] (inclusive, offsets into [text]) to mark as matches. */
data class Highlighted(val text: String, val ranges: List<IntRange>)

/**
 * The part of [text] to show for a search for [query], with its matches marked as the index
 * matches them: each typed word marks the start of words it begins (ignoring case and accents), a
 * phrase marks its words in a row. A text longer than [window] is cut to a [window]-long excerpt:
 * from the start, or around the first match when that lies further in, with `…` where it is cut.
 */
fun highlight(text: String, query: String, window: Int = 160): Highlighted {
    val terms = searchTerms(query).map { t -> words(t.text).map { it.folded } to t.prefix }.filter { it.first.isNotEmpty() }
    val ws = words(text)
    val found = mutableListOf<IntRange>()
    for (i in ws.indices) {
        for ((termWords, prefix) in terms) {
            if (i + termWords.size > ws.size) continue
            val fits = termWords.indices.all { j ->
                val w = ws[i + j].folded
                if (prefix && j == termWords.lastIndex) w.startsWith(termWords[j]) else w == termWords[j]
            }
            if (!fits) continue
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
    val ranges = merge(found)
    if (text.length <= window) return Highlighted(text, ranges)

    val first = ranges.firstOrNull()
    var start = if (first == null || first.last < window - 1) 0 else (first.first - window / 3).coerceIn(0, text.length - window)
    // Never cut a surrogate pair (an emoji) in half: the start steps past one, so the window holds.
    if (start > 0 && text[start].isLowSurrogate()) start++
    var end = minOf(text.length, start + window)
    if (end < text.length && text[end - 1].isHighSurrogate()) end--
    val lead = if (start > 0) "…" else ""
    val tail = if (end < text.length) "…" else ""
    // A match running past either cut is clipped to what shows.
    val shown = ranges.filter { it.last >= start && it.first < end }
        .map { (maxOf(it.first, start) - start + lead.length)..(minOf(it.last, end - 1) - start + lead.length) }
    return Highlighted(lead + text.substring(start, end) + tail, shown)
}

private fun merge(ranges: List<IntRange>): List<IntRange> {
    val out = mutableListOf<IntRange>()
    for (r in ranges.sortedBy { it.first }) {
        val prev = out.lastOrNull()
        if (prev != null && r.first <= prev.last + 1) out[out.lastIndex] = prev.first..maxOf(prev.last, r.last) else out += r
    }
    return out
}

package com.lattice.core.data.search

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.mood.Face
import kotlinx.datetime.LocalDate

/**
 * What a journal search asks for (#39). Every part that is set must hold; an empty filter
 * ([isEmpty]) finds nothing rather than the whole journal.
 */
data class SearchFilter(
    /** Typed words: each must start a word of the entry's text (see [matchExpression]). */
    val text: String = "",
    /** Each must hold. */
    val people: List<PersonFilter> = emptyList(),
    /** On each entry's own mood; an entry without a mood never matches. */
    val mood: MoodRange? = null,
    /** Each must hold, judged on the entry's whole day. */
    val trackers: List<TrackerCondition> = emptyList(),
    /** Any of them. Lowercase, as `entry_contexts` stores them. */
    val places: Set<String> = emptySet(),
    /** All of them. Lowercase. */
    val contexts: Set<String> = emptySet(),
    val kind: EntryKind? = null,
    val dates: DateRange? = null,
) {
    val isEmpty: Boolean
        get() = matchExpression(text) == null && people.isEmpty() && mood == null && trackers.isEmpty() &&
            places.isEmpty() && contexts.isEmpty() && kind == null && dates == null
}

data class PersonFilter(val personId: Long, val how: How) {
    /** WITH: a "with" tap in a check-in. MENTIONED: an `@handle` in the text. */
    enum class How { WITH, MENTIONED, EITHER }
}

/** Faces from [from] to [to], in either order. */
data class MoodRange(val from: Face, val to: Face)

/** A valence `v` is in range when `v > aboveExclusive` (if set) and `v <= atMost`. */
data class ValenceBounds(val aboveExclusive: Double?, val atMost: Double)

/**
 * The valence bounds that hold exactly the values [Face.nearest] maps into this range. A face
 * reaches up to the midpoint with the next face, inclusive, because a tie goes to the lower face.
 */
fun MoodRange.valenceBounds(): ValenceBounds {
    val faces = Face.entries
    val low = minOf(from, to)
    val high = maxOf(from, to)
    val above = if (low.ordinal == 0) null else (faces[low.ordinal - 1].valence + low.valence) / 2
    val atMost = if (high.ordinal == faces.lastIndex) high.valence else (high.valence + faces[high.ordinal + 1].valence) / 2
    return ValenceBounds(above, atMost)
}

data class TrackerCondition(val trackerId: Long, val test: TrackerTest)

/** Judged on a day's events for the tracker; a count or value tracker uses the day's total. */
sealed interface TrackerTest {
    /** Logged at least once that day. */
    data object Had : TrackerTest
    /** Not logged that day (a day with nothing logged counts). */
    data object DidNotHave : TrackerTest
    data class AtLeast(val n: Double) : TrackerTest
    /** Under [n]; a day with nothing logged does not count. */
    data class Below(val n: Double) : TrackerTest
}

/** Inclusive at both ends. */
data class DateRange(val from: LocalDate, val to: LocalDate)

/**
 * The FTS4 `MATCH` string for typed [text], or null when it holds no word. A `"quoted phrase"` stays
 * a phrase (an unclosed quote runs to the end); every other whitespace-separated word becomes a
 * quoted prefix, `"word*"` (FTS4's form: the star inside the quotes; FTS5's `"word"*` is not a
 * prefix in FTS4). Everything is inside quotes, so `OR`, `NEAR(` and `-x` are plain words. FTS4
 * has no escape inside quotes, so a `"` or `*` within a word becomes a space (the tokenizer splits
 * there anyway). A word or phrase with no letter or digit is dropped: the tokenizer would find
 * nothing in it.
 */
fun matchExpression(text: String): String? =
    searchTerms(text).takeIf { it.isNotEmpty() }?.joinToString(" ") { t -> "\"" + t.text + (if (t.prefix) "*" else "") + "\"" }

/** One typed word ([prefix]) or quoted phrase, cleaned as [matchExpression] describes. */
internal data class SearchTerm(val text: String, val prefix: Boolean)

/** At most this many words and phrases count: FTS4 refuses a deep MATCH tree, and a pasted note is not a search. */
internal const val MAX_SEARCH_TERMS = 32

/** The first [MAX_SEARCH_TERMS] words and phrases of typed [text], in order, as [matchExpression] reads them. */
internal fun searchTerms(text: String): List<SearchTerm> {
    val terms = mutableListOf<SearchTerm>()
    var i = 0
    while (i < text.length && terms.size < MAX_SEARCH_TERMS) {
        val c = text[i]
        when {
            c.isWhitespace() -> i++
            c == '"' -> {
                val end = text.indexOf('"', i + 1).let { if (it < 0) text.length else it }
                val phrase = text.substring(i + 1, end)
                if (hasWordChar(phrase)) terms += SearchTerm(clean(phrase), prefix = false)
                i = end + 1
            }
            else -> {
                var end = i
                while (end < text.length && !text[end].isWhitespace()) end++
                val word = text.substring(i, end)
                if (hasWordChar(word)) terms += SearchTerm(clean(word), prefix = true)
                i = end
            }
        }
    }
    return terms
}

/** FTS4 reads the MATCH string up to a NUL, so a NUL, like `"` and `*`, becomes a space. */
private fun clean(s: String): String = s.replace('"', ' ').replace('*', ' ').replace('\u0000', ' ').trim()

/** Whether [s] holds any char the index keeps in a word. */
private fun hasWordChar(s: String): Boolean = s.indices.any { wordCharLength(s, it) > 0 }

/**
 * The length (1 or 2) of the word character at [i] in [s], or 0 when it separates words. A letter
 * or digit in the Basic Multilingual Plane; above it, a surrogate pair whose code point lies in a
 * block of letters (historic scripts, mathematical letters, CJK ideographs) rather than emoji or
 * symbols. Common Kotlin has no category lookup for supplementary code points, so the blocks stand in.
 */
internal fun wordCharLength(s: String, i: Int): Int {
    val c = s[i]
    if (!c.isHighSurrogate()) return if (c.isLetterOrDigit()) 1 else 0
    if (i + 1 >= s.length || !s[i + 1].isLowSurrogate()) return 0
    val cp = 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
    val letters = cp in 0x10000..0x1CFFF || cp in 0x1D400..0x1D7FF || cp in 0x1E000..0x1EFFF || cp in 0x20000..0x3FFFF
    return if (letters) 2 else 0
}

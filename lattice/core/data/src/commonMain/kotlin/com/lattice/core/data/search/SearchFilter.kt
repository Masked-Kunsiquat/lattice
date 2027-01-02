package com.lattice.core.data.search

import com.lattice.core.data.mood.Face
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

/**
 * What a journal search asks for (#39). Every part that is set must hold; an empty filter
 * ([isEmpty]) finds nothing rather than the whole journal.
 */
@Serializable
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
    val dates: DateRange? = null,
) {
    val isEmpty: Boolean
        get() = matchExpression(text) == null && people.isEmpty() && mood == null && trackers.isEmpty() &&
            places.isEmpty() && contexts.isEmpty() && dates == null
}

@Serializable
data class PersonFilter(val personId: Long, val how: How) {
    /** WITH: a "with" tap in the entry form. MENTIONED: an `@handle` in the text. */
    enum class How { WITH, MENTIONED, EITHER }
}

/** Faces from [from] to [to], in either order. */
@Serializable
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

@Serializable
data class TrackerCondition(val trackerId: Long, val test: TrackerTest)

/**
 * Judged on a day's events for the tracker. [AtLeast] and [Below] use the day's amount: for a count or
 * toggle tracker the total, a tap with no value counting 1 (as `JournalRepository.trackerDay`); for a value tracker the sum of its real values
 * only, so a day with only bare taps has no amount and matches neither (#124, as Insights splits value days).
 */
@Serializable
sealed interface TrackerTest {
    /** Logged at least once that day. */
    @Serializable
    data object Had : TrackerTest

    /** Not logged that day (a day with nothing logged counts). */
    @Serializable
    data object DidNotHave : TrackerTest

    @Serializable
    data class AtLeast(val n: Double) : TrackerTest

    /** Under [n]; a day with nothing logged does not count. */
    @Serializable
    data class Below(val n: Double) : TrackerTest
}

/** Inclusive at both ends. */
@Serializable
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
    searchTerms(text).takeIf { it.isNotEmpty() }?.joinToString(" ") { it.match() }

/** This term alone as a `MATCH` string. */
internal fun SearchTerm.match(): String = "\"" + text + (if (prefix) "*" else "") + "\""

/**
 * Whether [term] (folded index words, its last a prefix when [prefix]) occurs in [words] (folded
 * index words) as the index matches it: a run of words in a row, the last one only begun when a prefix.
 */
internal fun containsTerm(words: List<String>, term: List<String>, prefix: Boolean): Boolean =
    term.isNotEmpty() && (0..words.size - term.size).any { i -> termFitsAt(words, i, term, prefix) }

internal fun termFitsAt(words: List<String>, i: Int, term: List<String>, prefix: Boolean): Boolean =
    i + term.size <= words.size &&
        term.indices.all { j -> if (prefix && j == term.lastIndex) words[i + j].startsWith(term[j]) else words[i + j] == term[j] }

/**
 * For each of [text]'s [searchTerms], the people whose name holds it as the index would match it
 * (#143): the ones a row shows by name where the text holds only their handle. [people] is each
 * person's id and name, a nickname as one more, archived people included.
 */
internal fun nameMatches(text: String, people: List<Pair<Long, String>>): List<List<Long>> {
    val terms = searchTerms(text)
    if (terms.isEmpty()) return emptyList()
    val names = people.map { (id, name) -> id to indexWords(name) }
    return terms.map { t ->
        val termWords = indexWords(t.text)
        names.filter { (_, words) -> containsTerm(words, termWords, t.prefix) }.map { it.first }.distinct()
    }
}

/** One typed word ([prefix]) or quoted phrase, cleaned as [matchExpression] describes. */
internal data class SearchTerm(val text: String, val prefix: Boolean)

/** At most this many words and phrases count: FTS4 refuses a deep MATCH tree, and a pasted note is not a search. */
internal const val MAX_SEARCH_TERMS = 32

/** How many words search looks for in [text], those in a phrase included: none for "..." or "?". */
fun searchedWords(text: String): Int = searchTerms(text).sumOf { term -> term.text.split(Regex("\\s+")).count { it.isNotEmpty() } }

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
                if (hasIndexWord(phrase)) terms += SearchTerm(clean(phrase), prefix = false)
                i = end + 1
            }

            else -> {
                var end = i
                while (end < text.length && !text[end].isWhitespace()) end++
                val word = text.substring(i, end)
                if (hasIndexWord(word)) terms += SearchTerm(clean(trimTrailingSeparators(word)), prefix = true)
                i = end
            }
        }
    }
    return terms
}

/**
 * Drops separators after a word's last letter or digit: `"walk.*"` is the exact word `walk` to
 * FTS4, because the `*` follows the `.`, not the word. A trailing accent the index drops goes too,
 * so one typed after the punctuation (`walk.` + U+0301) does not shield it.
 */
private fun trimTrailingSeparators(word: String): String {
    var end = word.length
    while (end > 0) {
        val start = if (end >= 2 && word[end - 1].isLowSurrogate() && word[end - 2].isHighSurrogate()) end - 2 else end - 1
        val cp = codePointAt(word, start)
        if (!isIndexSeparator(cp) && !isIndexDiacritic(cp)) break
        end = start
    }
    return word.substring(0, end)
}

/** FTS4 reads the MATCH string up to a NUL, so a NUL, like `"` and `*`, becomes a space. */
private fun clean(s: String): String = s.replace('"', ' ').replace('*', ' ').replace('\u0000', ' ').trim()

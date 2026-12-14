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
 * The FTS `MATCH` string for typed [text], or null when it holds no word. A `"quoted phrase"` stays a
 * phrase (an unclosed quote runs to the end); every other whitespace-separated word becomes a
 * quoted prefix, `"word"*`. Inside quotes a `"` is doubled, so nothing typed is FTS syntax: `OR`,
 * `NEAR(`, `-x` and `*` are plain words. A word or phrase with no letter or digit is dropped,
 * since the tokenizer would find nothing in it.
 */
fun matchExpression(text: String): String? {
    val parts = mutableListOf<String>()
    var i = 0
    while (i < text.length) {
        val c = text[i]
        when {
            c.isWhitespace() -> i++
            c == '"' -> {
                val end = text.indexOf('"', i + 1).let { if (it < 0) text.length else it }
                val phrase = text.substring(i + 1, end)
                if (phrase.any { it.isLetterOrDigit() }) parts += quote(phrase.trim())
                i = end + 1
            }
            else -> {
                var end = i
                while (end < text.length && !text[end].isWhitespace()) end++
                val word = text.substring(i, end)
                if (word.any { it.isLetterOrDigit() }) parts += quote(word) + "*"
                i = end
            }
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
}

private fun quote(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

package com.lattice.core.data.search

/*
 * Text as the search index's tokenizer (`unicode61`, `remove_diacritics=2`) reads it, from the
 * tables in IndexChars.kt. A word is a run of code points the tokenizer does not split on; the
 * combining marks in INDEX_DIACRITICS stay inside a word and fold away; every other code point
 * folds through INDEX_FOLD_FROM / INDEX_FOLD_TO or stays as it is. A lone surrogate reads as
 * U+FFFD, which SQLite also sees for it, and which separates.
 */

/** The UTF-16 length of the code point at [i] in [s]: 2 for a surrogate pair, else 1. */
internal fun codePointLength(s: String, i: Int): Int =
    if (s[i].isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) 2 else 1

/** The code point at [i] in [s]; a lone surrogate reads as U+FFFD. */
internal fun codePointAt(s: String, i: Int): Int {
    val c = s[i]
    return when {
        codePointLength(s, i) == 2 -> 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
        c.isSurrogate() -> 0xFFFD
        else -> c.code
    }
}

/** Whether the tokenizer splits words on [cp]. U+0000 is not in the table (SQLite ends the text there) and separates. */
internal fun isIndexSeparator(cp: Int): Boolean {
    if (cp == 0) return true
    var lo = 0
    var hi = INDEX_SEPARATORS.size / 2 - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        when {
            cp < INDEX_SEPARATORS[2 * mid] -> hi = mid - 1
            cp > INDEX_SEPARATORS[2 * mid + 1] -> lo = mid + 1
            else -> return true
        }
    }
    return false
}

/** Whether [cp] is a combining mark the tokenizer keeps in a word and then drops. */
internal fun isIndexDiacritic(cp: Int): Boolean = indexOf(INDEX_DIACRITICS, cp) >= 0

/** [cp] as the index stores it: case and accents folded. */
internal fun foldCodePoint(cp: Int): Int {
    val i = indexOf(INDEX_FOLD_FROM, cp)
    return if (i >= 0) INDEX_FOLD_TO[i] else cp
}

/** [c] as the search index sees it: lowercase, without its accent. */
fun foldForSearch(c: Char): Char = foldCodePoint(c.code).let { if (it < 0x10000) it.toChar() else c }

/** Whether [s] holds anything the index would keep as part of a word. */
internal fun hasIndexWord(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        val cp = codePointAt(s, i)
        if (!isIndexSeparator(cp) && !isIndexDiacritic(cp)) return true
        i += codePointLength(s, i)
    }
    return false
}

/** The tokens the index makes of [text], folded, in order. */
internal fun indexWords(text: String): List<String> = words(text).map { it.folded }

/** A word of the text: its UTF-16 bounds, its folded form, and for each folded char the original offset it ends at. */
internal class Word(val start: Int, val end: Int, val folded: String, val ends: IntArray)

/** The words of [s] as the index splits and folds them. */
internal fun words(s: String): List<Word> {
    val out = mutableListOf<Word>()
    var i = 0
    while (i < s.length) {
        if (isIndexSeparator(codePointAt(s, i))) {
            i += codePointLength(s, i)
            continue
        }
        val folded = StringBuilder()
        val ends = mutableListOf<Int>()
        var end = i
        while (end < s.length) {
            val cp = codePointAt(s, end)
            if (isIndexSeparator(cp)) break
            val n = codePointLength(s, end)
            if (!isIndexDiacritic(cp)) {
                val f = foldCodePoint(cp)
                if (f < 0x10000) {
                    folded.append(f.toChar())
                    ends += end + n
                } else {
                    folded.append((0xD800 + ((f - 0x10000) shr 10)).toChar()).append((0xDC00 + ((f - 0x10000) and 0x3FF)).toChar())
                    ends += end + n
                    ends += end + n
                }
            }
            end += n
        }
        if (folded.isNotEmpty()) out += Word(i, end, folded.toString(), ends.toIntArray())
        i = end
    }
    return out
}

private fun indexOf(sorted: IntArray, value: Int): Int {
    var lo = 0
    var hi = sorted.size - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        when {
            value < sorted[mid] -> hi = mid - 1
            value > sorted[mid] -> lo = mid + 1
            else -> return mid
        }
    }
    return -1
}

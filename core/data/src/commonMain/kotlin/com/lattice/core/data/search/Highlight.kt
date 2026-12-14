package com.lattice.core.data.search

/** [text] with [ranges] (inclusive, offsets into [text]) to mark as matches. */
data class Highlighted(val text: String, val ranges: List<IntRange>)

// Latin letters (Latin-1 to IPA, and Extended Additional, where Vietnamese lives) with a canonical
// decomposition to a plain letter (but not Ǡ ǡ, which the index keeps), plus ſ and ẛ (long s), and the letter `unicode61`
// (`remove_diacritics=2`) folds each to. Letters such as æ, ø, ß and ł have none and the index
// keeps them, so the fold does too. FoldAgreesWithIndexTest checks every letter against the index.
private const val ACCENTED = "ÀÁÂÃÄÅÇÈÉÊËÌÍÎÏÑÒÓÔÕÖÙÚÛÜÝàáâãäåçèéêëìíîïñòóôõöùúûüýÿĀāĂăĄąĆćĈĉĊċČčĎďĒēĔĕĖėĘęĚěĜĝĞğĠġĢģĤĥĨĩĪīĬĭĮįİĴĵĶķĹĺĻļĽľŃńŅņŇňŌōŎŏŐőŔŕŖŗŘřŚśŜŝŞşŠšŢţŤťŨũŪūŬŭŮůŰűŲųŴŵŶŷŸŹźŻżŽžƠơƯưǍǎǏǐǑǒǓǔǕǖǗǘǙǚǛǜǞǟǦǧǨǩǪǫǬǭǰǴǵǸǹǺǻȀȁȂȃȄȅȆȇȈȉȊȋȌȍȎȏȐȑȒȓȔȕȖȗȘșȚțȞȟȦȧȨȩȪȫȬȭȮȯȰȱȲȳḀḁḂḃḄḅḆḇḈḉḊḋḌḍḎḏḐḑḒḓḔḕḖḗḘḙḚḛḜḝḞḟḠḡḢḣḤḥḦḧḨḩḪḫḬḭḮḯḰḱḲḳḴḵḶḷḸḹḺḻḼḽḾḿṀṁṂṃṄṅṆṇṈṉṊṋṌṍṎṏṐṑṒṓṔṕṖṗṘṙṚṛṜṝṞṟṠṡṢṣṤṥṦṧṨṩṪṫṬṭṮṯṰṱṲṳṴṵṶṷṸṹṺṻṼṽṾṿẀẁẂẃẄẅẆẇẈẉẊẋẌẍẎẏẐẑẒẓẔẕẖẗẘẙẠạẢảẤấẦầẨẩẪẫẬậẮắẰằẲẳẴẵẶặẸẹẺẻẼẽẾếỀềỂểỄễỆệỈỉỊịỌọỎỏỐốỒồỔổỖỗỘộỚớỜờỞởỠỡỢợỤụỦủỨứỪừỬửỮữỰựỲỳỴỵỶỷỸỹſẛ"
private const val PLAIN = "aaaaaaceeeeiiiinooooouuuuyaaaaaaceeeeiiiinooooouuuuyyaaaaaaccccccccddeeeeeeeeeegggggggghhiiiiiiiiijjkkllllllnnnnnnoooooorrrrrrssssssssttttuuuuuuuuuuuuwwyyyzzzzzzoouuaaiioouuuuuuuuuuaaggkkoooojggnnaaaaaaeeeeiiiioooorrrruuuusstthhaaeeooooooooyyaabbbbbbccddddddddddeeeeeeeeeeffgghhhhhhhhhhiiiikkkkkkllllllllmmmmmmnnnnnnnnoooooooopppprrrrrrrrssssssssssttttttttuuuuuuuuuuvvvvwwwwwwwwwwxxxxyyzzzzzzhtwyaaaaaaaaaaaaaaaaaaaaaaaaeeeeeeeeeeeeeeeeiiiioooooooooooooooooooooooouuuuuuuuuuuuuuyyyyyyyyss"

// Greek letter variants `unicode61` folds into the plain letter (ς σ, ϐ β, ϑ θ, ϕ φ, ϖ π, ϰ κ, ϱ ρ, ϵ ε).
private const val GREEK_VARIANTS = "ςϐϑϕϖϰϱϵ"
private const val GREEK_PLAIN = "σβθφπκρε"

/** Ϳ (U+037F) is newer than the tokenizer's Unicode tables, which leave it as it is. */
private const val GREEK_YOT = '\u037F'

/** [c] as the search index sees it: lowercase, with a Latin accent removed and a Greek variant made plain. */
fun foldForSearch(c: Char): Char {
    val i = ACCENTED.indexOf(c)
    if (i >= 0) return PLAIN[i]
    if (c == GREEK_YOT) return c
    val lower = c.lowercaseChar()
    val g = GREEK_VARIANTS.indexOf(lower)
    return if (g >= 0) GREEK_PLAIN[g] else lower
}

/** A word of the text: its UTF-16 bounds, its folded form, and each folded char's original offset. */
private class Word(val start: Int, val end: Int, val folded: String, val offsets: IntArray)

/**
 * The words of [s] as the index splits them: runs of letters and digits (by code point, so a letter
 * outside the Basic Multilingual Plane counts) with any combining marks they carry; everything else,
 * `_` and emoji included, separates. Folding drops the combining marks, as `remove_diacritics` does,
 * and keeps a map back to the original offsets.
 */
private fun words(s: String): List<Word> {
    val out = mutableListOf<Word>()
    var i = 0
    while (i < s.length) {
        if (wordCharLength(s, i) == 0) { i++; continue }
        val folded = StringBuilder()
        val offsets = mutableListOf<Int>()
        var end = i
        while (end < s.length) {
            val n = wordCharLength(s, end)
            if (n == 0 && !(end > i && s[end].isCombiningMark())) break
            if (n == 0) { end++; continue } // a combining mark: part of the word, gone once folded
            for (k in 0 until n) {
                folded.append(if (n == 1) foldForSearch(s[end]) else s[end + k])
                offsets += end + k
            }
            end += n
        }
        out += Word(i, end, folded.toString(), offsets.toIntArray())
        i = end
    }
    return out
}

private fun Char.isCombiningMark(): Boolean =
    category == CharCategory.NON_SPACING_MARK || category == CharCategory.COMBINING_SPACING_MARK || category == CharCategory.ENCLOSING_MARK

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
            // A prefix ends after its last folded char, and takes the combining marks that follow it.
            val end = if (prefix) {
                var e = last.offsets[termWords.last().length - 1] + 1
                if (e < text.length && text[e - 1].isHighSurrogate()) e++
                while (e < last.end && text[e].isCombiningMark()) e++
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
    var end = minOf(text.length, start + window)
    // Never cut a surrogate pair (an emoji) in half.
    if (start > 0 && text[start].isLowSurrogate()) start--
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

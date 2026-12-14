package com.lattice.core.data.search

/** [text] with [ranges] (inclusive, offsets into [text]) to mark as matches. */
data class Highlighted(val text: String, val ranges: List<IntRange>)

// Latin letters (Latin-1 to IPA, and Extended Additional, where Vietnamese lives) with a canonical
// decomposition to a plain letter (but not Ǡ ǡ, which the index keeps), plus ſ and ẛ (long s), and the letter `unicode61`
// (`remove_diacritics=2`) folds each to. Letters such as æ, ø, ß and ł have none and the index
// keeps them, so the fold does too. FoldAgreesWithIndexTest checks every letter against the index.
private const val ACCENTED = "ÀÁÂÃÄÅÇÈÉÊËÌÍÎÏÑÒÓÔÕÖÙÚÛÜÝàáâãäåçèéêëìíîïñòóôõöùúûüýÿĀāĂăĄąĆćĈĉĊċČčĎďĒēĔĕĖėĘęĚěĜĝĞğĠġĢģĤĥĨĩĪīĬĭĮįİĴĵĶķĹĺĻļĽľŃńŅņŇňŌōŎŏŐőŔŕŖŗŘřŚśŜŝŞşŠšŢţŤťŨũŪūŬŭŮůŰűŲųŴŵŶŷŸŹźŻżŽžƠơƯưǍǎǏǐǑǒǓǔǕǖǗǘǙǚǛǜǞǟǦǧǨǩǪǫǬǭǰǴǵǸǹǺǻȀȁȂȃȄȅȆȇȈȉȊȋȌȍȎȏȐȑȒȓȔȕȖȗȘșȚțȞȟȦȧȨȩȪȫȬȭȮȯȰȱȲȳḀḁḂḃḄḅḆḇḈḉḊḋḌḍḎḏḐḑḒḓḔḕḖḗḘḙḚḛḜḝḞḟḠḡḢḣḤḥḦḧḨḩḪḫḬḭḮḯḰḱḲḳḴḵḶḷḸḹḺḻḼḽḾḿṀṁṂṃṄṅṆṇṈṉṊṋṌṍṎṏṐṑṒṓṔṕṖṗṘṙṚṛṜṝṞṟṠṡṢṣṤṥṦṧṨṩṪṫṬṭṮṯṰṱṲṳṴṵṶṷṸṹṺṻṼṽṾṿẀẁẂẃẄẅẆẇẈẉẊẋẌẍẎẏẐẑẒẓẔẕẖẗẘẙẠạẢảẤấẦầẨẩẪẫẬậẮắẰằẲẳẴẵẶặẸẹẺẻẼẽẾếỀềỂểỄễỆệỈỉỊịỌọỎỏỐốỒồỔổỖỗỘộỚớỜờỞởỠỡỢợỤụỦủỨứỪừỬửỮữỰựỲỳỴỵỶỷỸỹſẛ"
private const val PLAIN = "aaaaaaceeeeiiiinooooouuuuyaaaaaaceeeeiiiinooooouuuuyyaaaaaaccccccccddeeeeeeeeeegggggggghhiiiiiiiiijjkkllllllnnnnnnoooooorrrrrrssssssssttttuuuuuuuuuuuuwwyyyzzzzzzoouuaaiioouuuuuuuuuuaaggkkoooojggnnaaaaaaeeeeiiiioooorrrruuuusstthhaaeeooooooooyyaabbbbbbccddddddddddeeeeeeeeeeffgghhhhhhhhhhiiiikkkkkkllllllllmmmmmmnnnnnnnnoooooooopppprrrrrrrrssssssssssttttttttuuuuuuuuuuvvvvwwwwwwwwwwxxxxyyzzzzzzhtwyaaaaaaaaaaaaaaaaaaaaaaaaeeeeeeeeeeeeeeeeiiiioooooooooooooooooooooooouuuuuuuuuuuuuuyyyyyyyyss"

/** [c] as the search index sees it: lowercase, with a Latin accent removed. */
fun foldForSearch(c: Char): Char {
    val i = ACCENTED.indexOf(c)
    return if (i >= 0) PLAIN[i] else c.lowercaseChar()
}

private class Word(val start: Int, val end: Int, val folded: String)

/** The words of [s] as the index splits them: runs of letters and digits; everything else, `_` included, separates. */
private fun words(s: String): List<Word> {
    val out = mutableListOf<Word>()
    var i = 0
    while (i < s.length) {
        if (!s[i].isLetterOrDigit()) { i++; continue }
        var end = i
        while (end < s.length && s[end].isLetterOrDigit()) end++
        out += Word(i, end, s.substring(i, end).map(::foldForSearch).joinToString(""))
        i = end
    }
    return out
}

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
            val end = if (prefix) last.start + termWords.last().length else last.end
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
    val shown = ranges.filter { it.first >= start && it.last < end }.map { (it.first - start + lead.length)..(it.last - start + lead.length) }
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

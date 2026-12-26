package com.lattice.features.journal.saving

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The longest draft, as its encoded JSON, kept in the saved state. Measured on the encoded form
 * because escaping can double the text (each newline or quote becomes two characters). The saved
 * state travels in a Bundle, and a Bundle over the binder limit crashes the app when Android saves
 * it; a longer draft is not saved (Back still asks before discarding it).
 */
const val DRAFT_TEXT_CAP = 100_000

/** How many characters [text] takes inside a JSON string. */
internal fun escapedLength(text: CharSequence): Int = Json.encodeToString(String.serializer(), text.toString()).length - 2

/**
 * How much of [inserted] fits when it goes between [before] and [after] and all three together may take
 * [budget] characters escaped: its longest prefix that does, never ending inside a surrogate pair.
 */
internal fun insertedTextCut(before: CharSequence, inserted: CharSequence, after: CharSequence, budget: Int): Int {
    val room = budget - escapedLength(before) - escapedLength(after)
    if (escapedLength(inserted) <= room) return inserted.length
    // The escaped length grows with the prefix, so the longest one that fits is found by halving.
    var lo = 0
    var hi = inserted.length
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (escapedLength(inserted.subSequence(0, mid)) <= room) lo = mid else hi = mid - 1
    }
    return if (lo > 0 && lo < inserted.length && inserted[lo - 1].isHighSurrogate()) lo - 1 else lo
}

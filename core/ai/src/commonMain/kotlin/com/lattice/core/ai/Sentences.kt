package com.lattice.core.ai

/**
 * Splits [text] on newlines, and on `.`, `!` or `?` followed by whitespace. Trims, drops blanks,
 * keeps the punctuation.
 */
fun splitSentences(text: String): List<String> {
    val out = mutableListOf<String>()
    val current = StringBuilder()
    fun flush() {
        val s = current.toString().trim()
        if (s.isNotEmpty()) out += s
        current.clear()
    }
    for ((i, c) in text.withIndex()) {
        if (c == '\n' || c == '\r') {
            flush()
            continue
        }
        current.append(c)
        if ((c == '.' || c == '!' || c == '?') && text.getOrNull(i + 1)?.isWhitespace() == true) flush()
    }
    flush()
    return out
}

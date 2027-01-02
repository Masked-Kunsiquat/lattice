package shared.meaning

/**
 * [text] in parts of whole sentences, each with at most [mostWords] words: one sentence of a long text is found better
 * by itself than in the middle of all of it. A sentence that is longer is cut between two words. The parts are ranges
 * in [text], in order, without the spaces around them; a text without a letter or digit has none. What comes after
 * [MOST_PARTS] of them (about 10,000 words) is left out.
 */
fun partsOf(text: String, mostWords: Int = PART_WORDS): List<IntRange> {
    val parts = mutableListOf<IntRange>()
    var start = -1
    var end = -1
    var words = 0
    fun close() {
        if (parts.size < MOST_PARTS && start >= 0 && (start..end).any { text[it].isLetterOrDigit() }) parts += start..end
        start = -1
        words = 0
    }
    for (sentence in sentencesOf(text)) {
        val its = wordsIn(text, sentence)
        if (words > 0 && words + its.size > mostWords) close()
        for (word in its) {
            if (words == mostWords) close()
            if (start < 0) start = word.first
            end = word.last
            words++
        }
    }
    close()
    return parts
}

/** A book pasted into one entry would be more than a phone reads from its database as one row (2 MB). */
const val MOST_PARTS = 250

/** About three sentences. */
private const val PART_WORDS = 40

private fun sentencesOf(text: String): List<IntRange> {
    val sentences = mutableListOf<IntRange>()
    var start = 0
    for (i in text.indices) {
        val ends = text[i] == '\n' || (text[i] in ".!?…" && (i == text.lastIndex || text[i + 1].isWhitespace()))
        if (ends) {
            sentences += start..i
            start = i + 1
        }
    }
    if (start < text.length) sentences += start..text.lastIndex
    return sentences
}

private fun wordsIn(text: String, range: IntRange): List<IntRange> {
    val words = mutableListOf<IntRange>()
    var start = -1
    for (i in range) {
        if (text[i].isWhitespace()) {
            if (start >= 0) words += start until i
            start = -1
        } else if (start < 0) {
            start = i
        }
    }
    if (start >= 0) words += start..range.last
    return words
}

package shared.meaning

/**
 * Splits a text into the pieces of words the model knows, as numbers ("WordPiece", as BERT's uncased models do it):
 * lowercase, without accents, each punctuation mark by itself, then the longest known piece from the start of each word.
 * [vocabulary] is the model's `vocab.txt`, line by line: a piece's number is its line.
 */
class WordPieces(vocabulary: List<String>) {
    private val ids = HashMap<String, Int>(vocabulary.size * 2).also { map -> vocabulary.forEachIndexed { i, piece -> map[piece.trimEnd()] = i } }
    private val start = known("[CLS]")
    private val end = known("[SEP]")
    private val unknown = known("[UNK]")

    private fun known(piece: String): Long = requireNotNull(ids[piece]) { "no $piece in the word list" }.toLong()

    /** At most [most] numbers, the marks for start and end included. */
    fun of(text: String, most: Int = MOST_PIECES): LongArray {
        require(most >= 2) { "no room for the start and the end" }
        val pieces = ArrayList<Long>()
        pieces += start
        for (word in words(text)) {
            if (pieces.size >= most - 1) break
            addPieces(word, pieces)
        }
        while (pieces.size > most - 1) pieces.removeAt(pieces.lastIndex)
        pieces += end
        return pieces.toLongArray()
    }

    private fun words(text: String): List<String> {
        val words = mutableListOf<String>()
        val word = StringBuilder()
        fun close() {
            if (word.isNotEmpty()) words += word.toString()
            word.clear()
        }
        for (c in decomposed(text.lowercase())) {
            when {
                c.isWhitespace() -> close()

                c.category == CharCategory.NON_SPACING_MARK || c.category == CharCategory.CONTROL || c.category == CharCategory.FORMAT || c == '\uFFFD' -> Unit

                isMark(c) || isIdeograph(c) -> {
                    close()
                    words += c.toString()
                }

                else -> word.append(c)
            }
        }
        close()
        return words
    }

    private fun addPieces(word: String, into: MutableList<Long>) {
        if (word.length > LONGEST_WORD) {
            into += unknown
            return
        }
        val before = into.size
        var from = 0
        while (from < word.length) {
            var until = word.length
            var id: Int? = null
            while (until > from) {
                id = ids[if (from == 0) word.substring(0, until) else "##" + word.substring(from, until)]
                if (id != null) break
                until--
            }
            if (id == null) {
                // A word with a part the model doesn't know is unknown as a whole.
                while (into.size > before) into.removeAt(into.lastIndex)
                into += unknown
                return
            }
            into += id.toLong()
            from = until
        }
    }

    /** All ASCII signs count as punctuation, `$` and `+` too. */
    private fun isMark(c: Char): Boolean = c in '!'..'/' || c in ':'..'@' || c in '['..'`' || c in '{'..'~' || c.category in PUNCTUATION

    /** Each of them is a word, as the model learned Chinese and Japanese. */
    private fun isIdeograph(c: Char): Boolean = c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c in '\uF900'..'\uFAFF'

    private companion object {
        const val LONGEST_WORD = 100
        val PUNCTUATION = setOf(
            CharCategory.CONNECTOR_PUNCTUATION,
            CharCategory.DASH_PUNCTUATION,
            CharCategory.START_PUNCTUATION,
            CharCategory.END_PUNCTUATION,
            CharCategory.INITIAL_QUOTE_PUNCTUATION,
            CharCategory.FINAL_QUOTE_PUNCTUATION,
            CharCategory.OTHER_PUNCTUATION,
        )
    }
}

/** More than a part of an entry ever has; a very long question is cut. */
internal const val MOST_PIECES = 256

/** [text] with each accent as a character of its own (Unicode NFD). */
internal expect fun decomposed(text: String): String

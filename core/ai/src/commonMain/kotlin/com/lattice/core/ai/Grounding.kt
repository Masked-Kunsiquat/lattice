package com.lattice.core.ai

data class GroundedSuggestion(val sentenceIndex: Int, val text: String, val category: String)

private val WORD = Regex("""[\p{L}\p{N}']+""")

/** Lowercased words; curly apostrophes count as straight ones ("Sam’s" matches "Sam's"). */
private fun words(text: String): Sequence<String> =
    WORD.findAll(text.lowercase().replace('’', '\'').replace('‘', '\'')).map { it.value }

/**
 * Keeps only suggestions that are grounded in the entry: the index is in range, the category is
 * one of [SuggestionRequest.categories], and every word of the text appears in the sentence (a text
 * with no words at all must occur in the sentence literally).
 * The returned category is the request's own spelling, not the model's.
 * Drops texts already in [existing] (lowercased, trimmed) and duplicates, then takes the first [max].
 */
fun ground(
    request: SuggestionRequest,
    raw: List<RawSuggestion>,
    existing: Set<String>,
    max: Int = 3,
): List<GroundedSuggestion> {
    val seen = HashSet<String>()
    val out = mutableListOf<GroundedSuggestion>()
    for (r in raw) {
        if (out.size >= max) break
        val sentence = request.sentences.getOrNull(r.sentenceIndex) ?: continue
        val category = request.categories.firstOrNull { it.equals(r.category, ignoreCase = true) } ?: continue
        val text = (r.text ?: sentence).trim()
        if (text.isBlank()) continue
        val words = words(text).toList()
        if (words.isEmpty()) {
            // No words to check (a symbol, an emoji): only a literal piece of the sentence passes.
            if (!sentence.contains(text)) continue
        } else {
            val sentenceWords = words(sentence).toSet()
            if (!words.all { it in sentenceWords }) continue
        }
        val key = text.lowercase()
        if (key in existing || !seen.add(key)) continue
        out += GroundedSuggestion(r.sentenceIndex, text, category)
    }
    return out
}

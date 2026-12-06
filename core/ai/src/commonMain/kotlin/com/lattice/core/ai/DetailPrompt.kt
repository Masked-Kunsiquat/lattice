package com.lattice.core.ai

/**
 * The prompt for [DetailSuggester] and its plain-text reply format.
 *
 * Categories are numbered in the prompt and the reply names a category by its number, never by its
 * name: a name may itself contain `|` (`Food | drink`), and with `Food` also on the list a reply
 * naming categories could not be split unambiguously.
 */
object DetailPrompt {
    fun build(request: SuggestionRequest): String = buildString {
        appendLine("You read a journal entry, one numbered sentence per line.")
        appendLine("Return only facts about ${request.personName}.")
        appendLine("Copy the wording from one sentence. You may shorten it. Do not add words.")
        appendLine("Pick one category for each fact, by its number, from this list:")
        request.categories.forEachIndexed { i, c -> appendLine("Category $i: $c") }
        appendLine("Return at most 3 facts, one per line, in the form: sentence number | category number | text")
        appendLine("If a whole sentence is the fact, leave text empty. If there are no facts, return nothing.")
        appendLine()
        request.sentences.forEachIndexed { i, s -> appendLine("$i: $s") }
    }

    /**
     * Plain-text fallback: lines of `sentence number | category number | text`. The category number
     * indexes [categories] (the request's list, as numbered by [build]) and becomes that name.
     * Everything after the second `|` is the text, pipes included. Malformed lines and category
     * numbers out of range are ignored.
     */
    fun parsePlain(text: String, categories: List<String>): List<RawSuggestion> =
        text.lines().mapNotNull { line -> parseLine(line, categories) }

    private fun parseLine(line: String, categories: List<String>): RawSuggestion? {
        val first = line.indexOf('|')
        if (first < 0) return null
        val second = line.indexOf('|', first + 1)
        if (second < 0) return null
        val index = line.substring(0, first).trim().toIntOrNull() ?: return null
        val categoryIndex = line.substring(first + 1, second).trim().toIntOrNull() ?: return null
        val category = categories.getOrNull(categoryIndex) ?: return null
        return RawSuggestion(index, line.substring(second + 1).trim().ifEmpty { null }, category)
    }
}

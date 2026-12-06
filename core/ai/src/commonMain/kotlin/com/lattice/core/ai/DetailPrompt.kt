package com.lattice.core.ai

object DetailPrompt {
    fun build(request: SuggestionRequest): String = buildString {
        appendLine("You read a journal entry, one numbered sentence per line.")
        appendLine("Return only facts about ${request.personName}.")
        appendLine("Copy the wording from one sentence. You may shorten it. Do not add words.")
        appendLine("Pick one category from this list: ${request.categories.joinToString(", ")}.")
        appendLine("Return at most 3 facts, one per line, in the form: index | category | text")
        appendLine("If a whole sentence is the fact, leave text empty. If there are no facts, return nothing.")
        appendLine()
        request.sentences.forEachIndexed { i, s -> appendLine("$i: $s") }
    }

    /**
     * Plain-text fallback: lines of `index | category | text`. Malformed lines are ignored.
     *
     * A category name may itself contain `|` (`Food | drink`), so the category is matched against
     * the requested [categories] first, longest first (case-insensitive); only when none matches is
     * it the field up to the next `|`.
     */
    fun parsePlain(text: String, categories: List<String> = emptyList()): List<RawSuggestion> {
        val known = categories.filter { it.isNotBlank() }.sortedByDescending { it.length }
        return text.lines().mapNotNull { line -> parseLine(line, known) }
    }

    private fun parseLine(line: String, known: List<String>): RawSuggestion? {
        val firstPipe = line.indexOf('|')
        if (firstPipe < 0) return null
        val index = line.substring(0, firstPipe).trim().toIntOrNull() ?: return null
        val rest = line.substring(firstPipe + 1).trimStart()
        val (category, body) = matchKnown(rest, known) ?: run {
            val pipe = rest.indexOf('|')
            if (pipe < 0) return null
            rest.substring(0, pipe).trim() to rest.substring(pipe + 1)
        }
        if (category.isEmpty()) return null
        return RawSuggestion(index, body.trim().ifEmpty { null }, category)
    }

    /** [rest] starts with a known category name followed by `|`: that name and what follows the pipe. */
    private fun matchKnown(rest: String, known: List<String>): Pair<String, String>? {
        for (name in known) {
            if (!rest.startsWith(name, ignoreCase = true)) continue
            val after = rest.substring(name.length).trimStart()
            if (after.startsWith('|')) return rest.substring(0, name.length) to after.substring(1)
        }
        return null
    }
}

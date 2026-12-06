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

    /** Plain-text fallback: lines of `index | category | text`. Malformed lines are ignored. */
    fun parsePlain(text: String): List<RawSuggestion> = text.lines().mapNotNull { line ->
        val parts = line.split('|')
        if (parts.size < 3) return@mapNotNull null
        val index = parts[0].trim().toIntOrNull() ?: return@mapNotNull null
        val category = parts[1].trim()
        if (category.isEmpty()) return@mapNotNull null
        val body = parts.drop(2).joinToString("|").trim()
        RawSuggestion(index, body.ifEmpty { null }, category)
    }
}

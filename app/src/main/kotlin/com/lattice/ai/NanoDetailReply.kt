package com.lattice.ai

import com.google.mlkit.genai.schema.annotations.Generable
import com.google.mlkit.genai.schema.annotations.Guide
import com.lattice.core.ai.RawSuggestion

/**
 * Structured-output schema for Nano detail suggestions. The ML Kit schema compiler (KSP) generates
 * the `GenerableProvider`s. Public because the generated providers expose them publicly
 * (`internal` fails to compile).
 */
@Generable(description = "Facts about one person, each copied from one numbered sentence of a journal entry")
data class NanoDetailReply(
    @Guide(description = "At most three facts; empty when the entry says nothing about the person", maxItems = 3)
    val items: List<NanoDetailItem>,
)

@Generable(description = "One fact about the person")
data class NanoDetailItem(
    @Guide(description = "The number of the sentence the fact comes from")
    val sentenceIndex: Int,
    @Guide(description = "One category from the provided list")
    val category: String,
    @Guide(description = "Words copied from that sentence, possibly shortened; empty when the whole sentence is the fact")
    val text: String,
)

/**
 * The reply as [RawSuggestion]s. A category that matches one of [categories] ignoring case becomes
 * that canonical name; any other is kept as written (grounding drops it). Blank text becomes null
 * (the whole sentence).
 */
internal fun NanoDetailReply.toRawSuggestions(categories: List<String>): List<RawSuggestion> =
    items.map { item ->
        RawSuggestion(
            sentenceIndex = item.sentenceIndex,
            text = item.text.trim().ifEmpty { null },
            category = canonicalCategory(item.category, categories),
        )
    }

/** [category] trimmed, as the matching name in [categories] (ignoring case) if there is one. */
internal fun canonicalCategory(category: String, categories: List<String>): String {
    val trimmed = category.trim()
    return categories.firstOrNull { it.equals(trimmed, ignoreCase = true) } ?: trimmed
}

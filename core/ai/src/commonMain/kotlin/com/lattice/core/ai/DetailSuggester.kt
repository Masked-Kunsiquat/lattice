package com.lattice.core.ai

/** Category name for gift ideas; always appended to [SuggestionRequest.categories]. */
const val GIFT_IDEA = "Gift idea"

/** At most this many sentences go into one request. */
const val MAX_SENTENCES = 40

/** At most this many mentioned people get a request per entry. */
const val MAX_PEOPLE = 3

data class SuggestionRequest(
    val sentences: List<String>,
    val personName: String,
    /** The visible category names plus [GIFT_IDEA]. */
    val categories: List<String>,
)

data class RawSuggestion(val sentenceIndex: Int, val text: String?, val category: String)

/** Finds candidate person details in an entry's sentences. Throws [OnDeviceAiException]. */
interface DetailSuggester {
    suspend fun suggest(request: SuggestionRequest): List<RawSuggestion>
}

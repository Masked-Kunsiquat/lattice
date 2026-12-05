package com.lattice.core.ai

import kotlin.test.Test
import kotlin.test.assertEquals

class GroundingTest {
    private val request = SuggestionRequest(
        sentences = listOf("Sam loves hiking in the Alps.", "We had lunch."),
        personName = "Sam",
        categories = listOf("Likes", GIFT_IDEA),
    )

    @Test fun dropsInventedWords() {
        assertEquals(emptyList(), ground(request, listOf(RawSuggestion(0, "loves swimming", "Likes")), emptySet()))
    }

    @Test fun dropsBadIndex() {
        val raw = listOf(RawSuggestion(2, "x", "Likes"), RawSuggestion(-1, "x", "Likes"))
        assertEquals(emptyList(), ground(request, raw, emptySet()))
    }

    @Test fun dropsUnknownCategory() {
        assertEquals(emptyList(), ground(request, listOf(RawSuggestion(0, "loves hiking", "Hates")), emptySet()))
    }

    @Test fun nullTextUsesWholeSentence() {
        val out = ground(request, listOf(RawSuggestion(1, null, "likes")), emptySet())
        assertEquals(listOf(GroundedSuggestion(1, "We had lunch.", "Likes")), out)
    }

    @Test fun returnsTheRequestsCategorySpelling() {
        val out = ground(request, listOf(RawSuggestion(0, "hiking", "GIFT IDEA")), emptySet())
        assertEquals(listOf(GroundedSuggestion(0, "hiking", GIFT_IDEA)), out)
    }

    @Test fun shortenedTextKept() {
        val out = ground(request, listOf(RawSuggestion(0, "Loves hiking", "Likes")), emptySet())
        assertEquals(listOf(GroundedSuggestion(0, "Loves hiking", "Likes")), out)
    }

    @Test fun dropsExistingAndDuplicates() {
        val raw = listOf(
            RawSuggestion(0, "loves hiking", "Likes"),
            RawSuggestion(0, "Loves hiking ", "Likes"),
            RawSuggestion(0, "Alps", "Likes"),
            RawSuggestion(0, "in the Alps", "Likes"),
        )
        val out = ground(request, raw, setOf("alps"))
        assertEquals(listOf("loves hiking", "in the Alps"), out.map { it.text })
    }

    @Test fun dropsBlankText() {
        assertEquals(emptyList(), ground(request, listOf(RawSuggestion(0, "  ", "Likes")), emptySet()))
    }

    @Test fun capsAtThree() {
        val raw = listOf("Sam", "loves", "hiking", "Alps").map { RawSuggestion(0, it, "Likes") }
        assertEquals(3, ground(request, raw, emptySet()).size)
        assertEquals(2, ground(request, raw, emptySet(), max = 2).size)
    }
}

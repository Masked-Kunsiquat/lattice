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

    @Test fun curlyAndStraightApostrophesMatch() {
        val req = SuggestionRequest(listOf("Sam’s sister loves figs."), "Sam", listOf("Likes"))
        assertEquals(1, ground(req, listOf(RawSuggestion(0, "Sam's sister loves figs", "Likes")), emptySet()).size)
        val straight = SuggestionRequest(listOf("Sam's sister loves figs."), "Sam", listOf("Likes"))
        assertEquals(1, ground(straight, listOf(RawSuggestion(0, "Sam’s sister", "Likes")), emptySet()).size)
    }

    @Test fun quotesAroundWordsDoNotStopGrounding() {
        val req = SuggestionRequest(listOf("Sam said ‘loves hiking’ twice."), "Sam", listOf("Likes"))
        assertEquals(1, ground(req, listOf(RawSuggestion(0, "loves hiking", "Likes")), emptySet()).size)
        val straight = SuggestionRequest(listOf("Sam said 'loves hiking' twice."), "Sam", listOf("Likes"))
        assertEquals(1, ground(straight, listOf(RawSuggestion(0, "loves hiking", "Likes")), emptySet()).size)
    }

    @Test fun duplicatesCompareApostrophesNormalized() {
        val req = SuggestionRequest(listOf("Sam’s sister loves figs."), "Sam", listOf("Likes"))
        // Already saved with a straight apostrophe: the curly spelling is the same detail.
        assertEquals(0, ground(req, listOf(RawSuggestion(0, "Sam’s sister", "Likes")), setOf("sam's sister")).size)
        // Two spellings from the model make one card, keeping the first spelling as shown.
        val both = ground(req, listOf(RawSuggestion(0, "Sam’s sister", "Likes"), RawSuggestion(0, "Sam's sister", "Likes")), emptySet())
        assertEquals(listOf("Sam’s sister"), both.map { it.text })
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

    /** The gem emoji, U+1F48E: no word tokens at all. */
    private val gem = "💎"

    @Test fun dropsAWordlessTextThatIsNotInTheSentence() {
        val tea = request.copy(sentences = listOf("Sam likes tea."))
        assertEquals(emptyList(), ground(tea, listOf(RawSuggestion(0, gem, "Likes")), emptySet()))
        assertEquals(emptyList(), ground(tea, listOf(RawSuggestion(0, " - ", "Likes")), emptySet()))
    }

    @Test fun keepsAWordlessTextThatOccursInTheSentence() {
        val rings = request.copy(sentences = listOf("Sam loves $gem rings."))
        val out = ground(rings, listOf(RawSuggestion(0, gem, "Likes")), emptySet())
        assertEquals(listOf(GroundedSuggestion(0, gem, "Likes")), out)
    }
}

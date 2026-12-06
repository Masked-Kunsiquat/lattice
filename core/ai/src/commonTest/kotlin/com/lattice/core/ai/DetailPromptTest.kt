package com.lattice.core.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DetailPromptTest {
    @Test fun buildNumbersSentencesAndListsCategories() {
        val prompt = DetailPrompt.build(
            SuggestionRequest(listOf("Sam likes tea.", "He moved."), "Sam", listOf("Likes", GIFT_IDEA)),
        )
        assertTrue("0: Sam likes tea." in prompt)
        assertTrue("1: He moved." in prompt)
        assertTrue("Likes" in prompt && "Gift idea" in prompt)
        assertTrue("Sam" in prompt)
        assertTrue("at most 3" in prompt)
    }

    @Test fun parsePlainReadsPipeLines() {
        val out = DetailPrompt.parsePlain("0 | Likes | loves tea\n1 | Gift idea | \n 2|Likes|x")
        assertEquals(
            listOf(
                RawSuggestion(0, "loves tea", "Likes"),
                RawSuggestion(1, null, "Gift idea"),
                RawSuggestion(2, "x", "Likes"),
            ),
            out,
        )
    }

    @Test fun parsePlainIgnoresJunk() {
        val out = DetailPrompt.parsePlain("Here you go:\nabc | Likes | x\n0 | Likes\n\n3 | Likes | ok")
        assertEquals(listOf(RawSuggestion(3, "ok", "Likes")), out)
    }
}

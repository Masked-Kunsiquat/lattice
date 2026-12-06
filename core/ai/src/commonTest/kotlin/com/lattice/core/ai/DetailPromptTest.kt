package com.lattice.core.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DetailPromptTest {
    private val categories = listOf("Likes", GIFT_IDEA)

    @Test fun buildNumbersSentencesAndCategories() {
        val prompt = DetailPrompt.build(
            SuggestionRequest(listOf("Sam likes tea.", "He moved."), "Sam", categories),
        )
        assertTrue("0: Sam likes tea." in prompt)
        assertTrue("1: He moved." in prompt)
        assertTrue("Category 0: Likes" in prompt)
        assertTrue("Category 1: Gift idea" in prompt)
        assertTrue("sentence number | category number | text" in prompt)
        assertTrue("Sam" in prompt)
        assertTrue("at most 3" in prompt)
    }

    @Test fun parsePlainReadsPipeLines() {
        val out = DetailPrompt.parsePlain("0 | 0 | loves tea\n1 | 1 | \n 2|0|x", categories)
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
        val out = DetailPrompt.parsePlain(
            "Here you go:\nabc | 0 | x\n0 | 0\n0 | Likes | x\n0 | 5 | x\n0 | -1 | x\n\n3 | 0 | ok",
            categories,
        )
        assertEquals(listOf(RawSuggestion(3, "ok", "Likes")), out)
    }

    @Test fun categoryNumbersKeepNamesWithAPipeUnambiguous() {
        val pipeCategories = listOf("Food", "Food | drink")
        val prompt = DetailPrompt.build(SuggestionRequest(listOf("Sam chose drink | tea."), "Sam", pipeCategories))
        assertTrue("Category 0: Food\n" in prompt.replace("\r\n", "\n"))
        assertTrue("Category 1: Food | drink" in prompt)
        val out = DetailPrompt.parsePlain("0 | 0 | drink | tea.\n0 | 1 | tea.\n0 | 1 |", pipeCategories)
        assertEquals(
            listOf(
                // Category Food; the pipe belongs to the text.
                RawSuggestion(0, "drink | tea.", "Food"),
                RawSuggestion(0, "tea.", "Food | drink"),
                RawSuggestion(0, null, "Food | drink"),
            ),
            out,
        )
    }
}

package com.lattice.core.ai

import kotlin.test.Test
import kotlin.test.assertEquals

class SentencesTest {
    @Test fun splitsOnPunctuationFollowedBySpaceKeepingPunctuation() {
        assertEquals(
            listOf("Sam likes tea.", "He is moving!", "Really?"),
            splitSentences("Sam likes tea. He is moving! Really?"),
        )
    }

    @Test fun splitsOnNewlines() {
        assertEquals(listOf("one", "two"), splitSentences("one\ntwo"))
    }

    @Test fun doesNotSplitInsideWordsOrNumbers() {
        assertEquals(listOf("It costs 3.50 today."), splitSentences("It costs 3.50 today."))
    }

    @Test fun dropsBlanksAndTrims() {
        assertEquals(listOf("a.", "b"), splitSentences("  a. \n\n   \n b  "))
        assertEquals(emptyList(), splitSentences("  \n "))
    }
}

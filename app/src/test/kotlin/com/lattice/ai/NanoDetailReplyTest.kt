package com.lattice.ai

import com.lattice.core.ai.GIFT_IDEA
import com.lattice.core.ai.RawSuggestion
import org.junit.Assert.assertEquals
import org.junit.Test

class NanoDetailReplyTest {
    private val categories = listOf("Notes", "Likes", "Dislikes", GIFT_IDEA)

    @Test fun `category numbers map to the request's names`() {
        val reply = NanoDetailReply(
            listOf(
                NanoDetailItem(0, 1, "jazz"),
                NanoDetailItem(1, 3, "a red scarf"),
            ),
        )
        assertEquals(
            listOf(RawSuggestion(0, "jazz", "Likes"), RawSuggestion(1, "a red scarf", GIFT_IDEA)),
            reply.toRawSuggestions(categories),
        )
    }

    @Test fun `category numbers out of range are dropped`() {
        val reply = NanoDetailReply(listOf(NanoDetailItem(0, 4, "chess"), NanoDetailItem(0, -1, "chess")))
        assertEquals(emptyList<RawSuggestion>(), reply.toRawSuggestions(categories))
    }

    @Test fun `a category name with a pipe is kept whole`() {
        val reply = NanoDetailReply(listOf(NanoDetailItem(0, 1, "drink | tea.")))
        assertEquals(
            listOf(RawSuggestion(0, "drink | tea.", "Food | drink")),
            reply.toRawSuggestions(listOf("Food", "Food | drink")),
        )
    }

    @Test fun `blank text means the whole sentence`() {
        val reply = NanoDetailReply(listOf(NanoDetailItem(2, 0, "  ")))
        assertEquals(listOf(RawSuggestion(2, null, "Notes")), reply.toRawSuggestions(categories))
    }

    @Test fun `an empty reply has no suggestions`() {
        assertEquals(emptyList<RawSuggestion>(), NanoDetailReply(emptyList()).toRawSuggestions(categories))
    }
}

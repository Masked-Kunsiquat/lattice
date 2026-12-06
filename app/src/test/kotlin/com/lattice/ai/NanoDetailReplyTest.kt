package com.lattice.ai

import com.lattice.core.ai.GIFT_IDEA
import com.lattice.core.ai.RawSuggestion
import org.junit.Assert.assertEquals
import org.junit.Test

class NanoDetailReplyTest {
    private val categories = listOf("Notes", "Likes", "Dislikes", GIFT_IDEA)

    @Test fun `categories map to the request's spelling ignoring case`() {
        val reply = NanoDetailReply(
            listOf(
                NanoDetailItem(0, "likes", "jazz"),
                NanoDetailItem(1, " GIFT IDEA ", "a red scarf"),
            ),
        )
        assertEquals(
            listOf(RawSuggestion(0, "jazz", "Likes"), RawSuggestion(1, "a red scarf", GIFT_IDEA)),
            reply.toRawSuggestions(categories),
        )
    }

    @Test fun `unknown categories are kept as written for grounding to drop`() {
        val reply = NanoDetailReply(listOf(NanoDetailItem(0, "Hobbies", "chess")))
        assertEquals(listOf(RawSuggestion(0, "chess", "Hobbies")), reply.toRawSuggestions(categories))
    }

    @Test fun `blank text means the whole sentence`() {
        val reply = NanoDetailReply(listOf(NanoDetailItem(2, "Notes", "  ")))
        assertEquals(listOf(RawSuggestion(2, null, "Notes")), reply.toRawSuggestions(categories))
    }

    @Test fun `an empty reply has no suggestions`() {
        assertEquals(emptyList<RawSuggestion>(), NanoDetailReply(emptyList()).toRawSuggestions(categories))
    }
}

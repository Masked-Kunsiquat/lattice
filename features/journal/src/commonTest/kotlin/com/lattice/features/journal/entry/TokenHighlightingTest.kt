package com.lattice.features.journal.entry

import com.lattice.core.data.tokens.TokenKind
import kotlin.test.Test
import kotlin.test.assertEquals

class TokenHighlightingTest {
    @Test fun spansMatchParser() {
        val text = "@sam #coffee(2) +work ~home"
        val spans = tokenSpans(text)
        assertEquals(
            listOf(TokenKind.PERSON, TokenKind.TRACKER, TokenKind.CONTEXT, TokenKind.PLACE),
            spans.map { it.kind },
        )
        assertEquals("#coffee(2)", text.substring(spans[1].start, spans[1].endExclusive))
        assertEquals("@sam", text.substring(spans[0].start, spans[0].endExclusive))
    }
}

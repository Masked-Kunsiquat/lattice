package com.lattice.core.data.tokens

import kotlin.test.Test
import kotlin.test.assertEquals

class TokenScanTest {
    @Test fun valueParenIsConsumedIntoTheSpan() {
        assertEquals(listOf(TokenSpan(0, 10, TokenKind.TRACKER)), TokenParser.scan("#coffee(2)"))
    }

    @Test fun nonNumericParenIsNotConsumed() {
        assertEquals(listOf(TokenSpan(0, 9, TokenKind.TRACKER)), TokenParser.scan("#headache(again)"))
    }

    @Test fun allFourKindsInOrder() {
        val spans = TokenParser.scan("a @sam #w +x ~y")
        assertEquals(
            listOf(
                TokenSpan(2, 6, TokenKind.PERSON),
                TokenSpan(7, 9, TokenKind.TRACKER),
                TokenSpan(10, 12, TokenKind.CONTEXT),
                TokenSpan(13, 15, TokenKind.PLACE),
            ),
            spans,
        )
    }

    @Test fun emailYieldsNoSpan() = assertEquals(emptyList(), TokenParser.scan("mail sam@example.com"))
}

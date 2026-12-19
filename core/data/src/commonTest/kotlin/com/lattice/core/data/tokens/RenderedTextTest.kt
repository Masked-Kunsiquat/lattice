package com.lattice.core.data.tokens

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Tokens as the timeline shows them (#129): names for handles, no symbols, the text unchanged. */
class RenderedTextTest {
    private val names = mapOf("noor" to "Noor Haddad")

    private fun RenderedText.shown(t: RenderedToken) = text.substring(t.range.first, t.range.last + 1)

    @Test fun aPersonShowsTheirName() {
        val r = renderTokens("Lunch with @noor", names)
        assertEquals("Lunch with Noor Haddad", r.text)
        assertEquals(listOf("Noor Haddad" to TokenKind.PERSON), r.tokens.map { r.shown(it) to it.kind })
    }

    @Test fun anUnknownHandleShowsItself() {
        val r = renderTokens("Coffee with @sam", emptyMap())
        assertEquals("Coffee with sam", r.text)
        assertEquals(listOf("sam" to TokenKind.PERSON), r.tokens.map { r.shown(it) to it.kind })
    }

    @Test fun contextsAndPlacesDropTheirSymbol() {
        val r = renderTokens("Team lunch ~office +work", names)
        assertEquals("Team lunch office work", r.text)
        assertEquals(listOf("office" to TokenKind.PLACE, "work" to TokenKind.CONTEXT), r.tokens.map { r.shown(it) to it.kind })
    }

    @Test fun underscoresShowAsSpaces() {
        val r = renderTokens("~market_square +deep_work #long_walk(2) @no_name", emptyMap())
        assertEquals("market square deep work long walk 2 no_name", r.text)
        assertEquals(4, r.tokens.size)
    }

    /** A raw offset never maps between the two halves of an emoji in the shown name. */
    @Test fun offsetsStayOnCodePointBoundaries() {
        val r = renderTokens("@ab", mapOf("ab" to "\uD83D\uDE00"))
        assertEquals(listOf(0, 0, 0, 2), r.rawToShown.toList())
    }

    @Test fun aTrackerShowsItsValue() {
        assertEquals("coffee 2 done", renderTokens("#coffee(2) done", names).text)
        assertEquals("walk", renderTokens("#walk", names).text)
    }

    @Test fun offsetsMapEveryRawChar() {
        val raw = "\u2615 @noor x"
        val r = renderTokens(raw, names)
        assertEquals("\u2615 Noor Haddad x", r.text)
        assertEquals(raw.length + 1, r.rawToShown.size)
        assertTrue(r.rawToShown.toList().zipWithNext().all { (a, b) -> a <= b }, "monotonic")
        assertEquals(r.tokens.single().range.first, r.rawToShown[raw.indexOf('@')])
        assertEquals(r.text.length, r.rawToShown.last())
        assertEquals(r.text.indexOf('x'), r.rawToShown[raw.indexOf('x')])
    }

    @Test fun plainTextIsUnchanged() {
        val r = renderTokens("Just a quiet day.", names)
        assertEquals("Just a quiet day.", r.text)
        assertEquals(emptyList(), r.tokens)
        assertEquals((0.."Just a quiet day.".length).toList(), r.rawToShown.toList())
    }

    /** A blank name (a hand-edited backup can carry one) shows the handle, never an empty token. */
    @Test fun aBlankNameShowsTheHandle() {
        assertEquals("with noor", renderTokens("with @noor", mapOf("noor" to "")).text)
        assertEquals("with noor", renderTokens("with @noor", mapOf("noor" to "  ")).text)
    }

    @Test fun anEmptyTrackerValueAddsNoSpace() {
        assertEquals("walk done", renderTokens("#walk() done", emptyMap()).text)
    }
}

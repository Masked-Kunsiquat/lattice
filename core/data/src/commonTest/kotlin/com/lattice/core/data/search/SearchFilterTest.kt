package com.lattice.core.data.search

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.mood.Face
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json

class SearchFilterTest {

    @Test fun wordsBecomeQuotedPrefixes() {
        assertEquals("\"walk*\" \"Park*\"", matchExpression("walk  Park"))
    }

    @Test fun aQuotedPhraseStaysAPhrase() {
        assertEquals("\"say*\" \"hi there\"", matchExpression("say \"hi there\""))
        // An unclosed quote runs to the end.
        assertEquals("\"hi there\"", matchExpression("\"hi there"))
    }

    @Test fun aQuoteOrStarInsideAWordBreaksIt() {
        // FTS4 has no escape inside quotes; the tokenizer splits on both anyway.
        assertEquals("\"a b*\"", matchExpression("a\"b"))
        assertEquals("\"wa lk*\"", matchExpression("wa*lk"))
        assertEquals("\"wa lk\"", matchExpression("\"wa*lk\""))
    }

    @Test fun textWithNoWordIsNoTextFilter() {
        assertNull(matchExpression(""))
        assertNull(matchExpression("   "))
        assertNull(matchExpression("\"\""))
        assertNull(matchExpression("**"))
        assertNull(matchExpression("("))
        assertNull(matchExpression("\uD83D\uDE00"))
    }

    @Test fun lettersOutsideTheBmpAreWordsButEmojiAreNot() {
        assertEquals("\"\uD840\uDC00*\"", matchExpression("\uD840\uDC00"))
        assertEquals("\"\uD801\uDC00b*\"", matchExpression("\uD801\uDC00b"))
        // The index splits on emoji Unicode 6.1 already had (😀, flags), and keeps later ones (🙂) as words.
        assertNull(matchExpression("\uD83D\uDE00 \uD83C\uDDEB\uD83C\uDDF7"))
        assertEquals("\"\uD83D\uDE42*\"", matchExpression("\uD83D\uDE42"))
        assertEquals("\"\uD83E\uDFF0*\"", matchExpression("\uD83E\uDFF0")) // a segmented digit
    }

    @Test fun trailingPunctuationKeepsThePrefix() {
        assertEquals("\"walk*\"", matchExpression("walk."))
        assertEquals("\"walk*\" \"home*\"", matchExpression("walk, home!?"))
        assertEquals("\"rock'n*\"", matchExpression("rock'n"))
    }

    @Test fun anAccentAfterTrailingPunctuationKeepsThePrefix() {
        assertEquals("\"walk*\"", matchExpression("walk.́"))
    }

    @Test fun filterRoundTripsAsJson() {
        val filter = SearchFilter(
            text = "walk \"the dog\"",
            people = listOf(PersonFilter(3, PersonFilter.How.WITH), PersonFilter(4, PersonFilter.How.EITHER)),
            mood = MoodRange(Face.BAD, Face.GOOD),
            trackers = listOf(
                TrackerCondition(1, TrackerTest.AtLeast(6.0)),
                TrackerCondition(2, TrackerTest.Below(2.5)),
                TrackerCondition(5, TrackerTest.Had),
                TrackerCondition(6, TrackerTest.DidNotHave),
            ),
            places = setOf("park"),
            contexts = setOf("work", "rain"),
            kind = EntryKind.CHECKIN,
            dates = DateRange(LocalDate(2026, 1, 1), LocalDate(2026, 12, 31)),
        )
        assertEquals(filter, Json.decodeFromString<SearchFilter>(Json.encodeToString(filter)))
        assertEquals(SearchFilter(), Json.decodeFromString<SearchFilter>(Json.encodeToString(SearchFilter())))
    }

    @Test fun aNulAloneIsNoText() {
        assertNull(matchExpression("\u0000"))
        assertNull(matchExpression("\"\u0000\""))
    }

    @Test fun aNulCharacterIsASeparator() {
        assertEquals("\"foo bar*\"", matchExpression("foo\u0000bar"))
        assertEquals("\"foo bar\"", matchExpression("\"foo\u0000bar\""))
    }

    @Test fun operatorsArePlainWords() {
        assertEquals("\"OR*\"", matchExpression("OR"))
        assertEquals("\"NEAR*\"", matchExpression("NEAR("))
        assertEquals("\"-x*\"", matchExpression("-x"))
        assertEquals("\"rain*\" \"OR*\" \"sun*\"", matchExpression("rain OR sun"))
    }

    @Test fun longTextIsCappedAtThirtyTwoTerms() {
        val expr = matchExpression((1..5000).joinToString(" ") { "word$it" })!!
        assertEquals(32, expr.split("\" \"").size)
        assertTrue(expr.startsWith("\"word1*\""))
    }

    @Test fun moodBoundsAgreeWithNearest() {
        for (a in Face.entries) {
            for (b in Face.entries) {
                val bounds = MoodRange(a, b).valenceBounds()
                val low = minOf(a, b)
                val high = maxOf(a, b)
                for (i in -100..100) {
                    val v = i / 100.0
                    val inBounds = (bounds.aboveExclusive == null || v > bounds.aboveExclusive) && v <= bounds.atMost
                    assertEquals(Face.nearest(v) in low..high, inBounds, "range $a..$b at $v")
                }
            }
        }
    }

    @Test fun moodBoundsAtTheNamedPoints() {
        assertEquals(ValenceBounds(aboveExclusive = -0.75, atMost = 0.25), MoodRange(Face.BAD, Face.MEH).valenceBounds())
        assertEquals(ValenceBounds(aboveExclusive = null, atMost = -0.75), MoodRange(Face.AWFUL, Face.AWFUL).valenceBounds())
        assertEquals(ValenceBounds(aboveExclusive = 0.75, atMost = 1.0), MoodRange(Face.GREAT, Face.GREAT).valenceBounds())
        // Given in either order.
        assertEquals(MoodRange(Face.BAD, Face.MEH).valenceBounds(), MoodRange(Face.MEH, Face.BAD).valenceBounds())
    }

    @Test fun emptyMeansNothingToSearchFor() {
        assertTrue(SearchFilter().isEmpty)
        assertTrue(SearchFilter(text = "  \"\" ").isEmpty)
        assertFalse(SearchFilter(text = "walk").isEmpty)
        assertFalse(SearchFilter(kind = EntryKind.CHECKIN).isEmpty)
        assertFalse(SearchFilter(mood = MoodRange(Face.BAD, Face.BAD)).isEmpty)
        assertFalse(SearchFilter(trackers = listOf(TrackerCondition(1, TrackerTest.Had))).isEmpty)
        assertFalse(SearchFilter(people = listOf(PersonFilter(1, PersonFilter.How.EITHER))).isEmpty)
        assertFalse(SearchFilter(places = setOf("home")).isEmpty)
        assertFalse(SearchFilter(contexts = setOf("rain")).isEmpty)
    }
}

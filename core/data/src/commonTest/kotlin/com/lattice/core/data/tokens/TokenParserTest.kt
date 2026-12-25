package com.lattice.core.data.tokens

import kotlin.test.Test
import kotlin.test.assertEquals

class TokenParserTest {
    private fun p(s: String) = TokenParser.parse(s)

    @Test fun parsesAllFourKinds() {
        val t = p("Lunch with @Sam at ~cafe_luna, #coffee(2) and #walk +work")
        assertEquals(setOf("sam"), t.people)
        assertEquals(listOf(TrackerToken("coffee", 2.0), TrackerToken("walk", null)), t.trackers)
        assertEquals(setOf("work"), t.contexts)
        assertEquals(setOf("cafe_luna"), t.places)
    }

    @Test fun decimalValuesAcceptDotOrComma() {
        assertEquals(listOf(TrackerToken("sleep", 7.5), TrackerToken("sleep", 6.25)), p("#sleep(7.5) #sleep(6,25)").trackers)
    }

    @Test fun nonNumericValueKeepsTagDropsValue() = assertEquals(listOf(TrackerToken("sleep", null)), p("#sleep(lots)").trackers)

    @Test fun emailIsNotAMention() = assertEquals(emptySet(), p("mail sam@example.com").people)

    @Test fun urlFragmentIsNotATracker() = assertEquals(emptyList(), p("see https://x.com/#top").trackers)

    @Test fun possessiveAndTrailingPunctuationStop() = assertEquals(setOf("sam", "jo"), p("@Sam's idea, then @jo.").people)

    @Test fun languageNameIsNotATracker() = assertEquals(emptyList(), p("I wrote C# today").trackers)

    @Test fun unicodeLettersAllowed() = assertEquals(setOf("zoë"), p("with @Zoë").people)

    @Test fun bareSigilsIgnored() = assertEquals(ParsedTokens(emptySet(), emptyList(), emptySet(), emptySet()), p("@ # + ~ a + b"))

    @Test fun repeatedTrackerKeepsEachOccurrence() = assertEquals(2, p("#coffee #coffee").trackers.size)

    @Test fun openingBracketOrQuoteMayPrecede() = assertEquals(setOf("sam"), p("(\"@sam\")").people)

    @Test fun parenWithProseDoesNotSwallowMentions() {
        val t = p("#headache(again, ask @dr_lee)")
        assertEquals(listOf(TrackerToken("headache", null)), t.trackers)
        assertEquals(setOf("dr_lee"), t.people)
    }

    @Test fun unclosedParenAcrossNewline() {
        val t = p("#walk(ish\nwith @sam (aside)")
        assertEquals(listOf(TrackerToken("walk", null)), t.trackers)
        assertEquals(setOf("sam"), t.people)
    }

    @Test fun thousandsSeparatorDropsValue() = assertEquals(listOf(TrackerToken("spent", null)), p("#spent(1,000)").trackers)

    @Test fun nonFiniteRejected() {
        assertEquals(listOf(TrackerToken("x", null)), p("#x(NaN)").trackers)
        assertEquals(listOf(TrackerToken("x", null)), p("#x(1e5)").trackers)
    }

    @Test fun negativeValue() = assertEquals(listOf(TrackerToken("temp", -3.0)), p("#temp(-3)").trackers)
}

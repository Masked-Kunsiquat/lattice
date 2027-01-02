package com.lattice.core.data.search

import com.lattice.core.data.tokens.TokenKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.time.measureTime

class HighlightTest {
    private fun Highlighted.marked(): List<String> = ranges.map { text.substring(it) }

    /** Each match looks only at the tokens near it: a long entry of tokens all matching stays quick. */
    @Test fun manyTokensHighlightQuickly() {
        val raw = "#w ".repeat(100_000)
        // The best of three: one slow spell on a shared CI runner is not the code getting slower.
        val took = (1..3).minOf { TimeSource.Monotonic.measureTime { highlightRendered(raw, "w", emptyMap()) } }
        assertTrue(took < 2.seconds, "took $took")
    }

    /** A match still marks every token it touches, with tokens and matches both in order. */
    @Test fun eachMatchMarksTheTokensItTouches() {
        val h = highlightRendered("#walk then ~park and #walk", "walk park", emptyMap())
        assertEquals(listOf("walk", "park", "walk"), h.marked())
    }

    @Test fun wordsAreMarkedIgnoringCaseAndAccents() {
        assertEquals(listOf("walk", "café"), highlight("Long walk to the café", "WALK cafe").marked())
    }

    @Test fun aWordMarksTheStartOfLongerWords() {
        val h = highlight("walking", "walk")
        assertEquals(listOf(0..3), h.ranges)
    }

    @Test fun underscoreSeparatesWords() {
        assertEquals(listOf("shop"), highlight("~coffee_shop later", "shop").marked())
    }

    @Test fun onlyWordStartsMatch() {
        assertEquals(emptyList(), highlight("showcase", "case").ranges)
    }

    @Test fun aPhraseIsMarkedWhole() {
        assertEquals(listOf("hi there"), highlight("hi there friend, there", "\"hi there\"").marked())
        // A quote inside a word makes it a phrase too, as in the index.
        assertEquals(listOf("a b"), highlight("x a b", "a\"b").marked())
    }

    @Test fun aLateMatchGetsAnExcerptAroundIt() {
        val text = "word ".repeat(180) + "kayak " + "tail ".repeat(20)
        val h = highlight(text, "kayak", window = 160)
        assertTrue(h.text.startsWith("…"), h.text)
        assertTrue(h.text.length <= 162, "${h.text.length}")
        assertEquals(listOf("kayak"), h.marked())
    }

    @Test fun noMatchShowsTheStart() {
        val text = "first words ".repeat(40)
        val h = highlight(text, "zebra", window = 160)
        assertEquals(emptyList(), h.ranges)
        assertTrue(text.startsWith(h.text.removeSuffix("…")))
        assertTrue(h.text.length <= 162)
    }

    @Test fun shortTextIsWhole() {
        assertEquals("Long walk", highlight("Long walk", "walk").text)
        assertEquals("Long walk", highlight("Long walk", "").text)
    }

    @Test fun vietnameseAndRomanianAreMarked() {
        assertEquals(listOf("phở"), highlight("Bowl of phở", "pho").marked())
        assertEquals(listOf("știu"), highlight("nu știu", "stiu").marked())
        assertEquals(listOf("Huế"), highlight("Trip to Huế", "hue").marked())
    }

    @Test fun anExcerptNeverSplitsAnEmoji() {
        val emoji = "\uD83D\uDE42"
        for (pad in 0..80) {
            val text = "a".repeat(pad) + (emoji + " ").repeat(120) + "kayak" + " tail".repeat(60)
            val h = highlight(text, "kayak", window = 160)
            val body = h.text.removePrefix("…").removeSuffix("…")
            assertTrue(!body.first().isLowSurrogate() && !body.last().isHighSurrogate(), "pad $pad")
            assertEquals(listOf("kayak"), h.marked())
        }
    }

    @Test fun aMatchRunningPastTheExcerptIsClipped() {
        val phrase = List(40) { "word" }.joinToString(" ")
        val h = highlight(phrase + " end", "\"$phrase\"", window = 160)
        assertEquals(1, h.ranges.size)
        assertTrue(h.ranges.single().last <= h.text.length - 1)
        assertTrue(h.text.substring(h.ranges.single()).startsWith("word word"))
    }

    @Test fun finalSigmaIsSigma() {
        assertEquals(listOf("ος"), highlight("λόγος ος", "οσ").marked())
        assertEquals(listOf("οσ"), highlight("οσ", "ος").marked())
    }

    @Test fun aCombiningMarkStaysInItsWord() {
        val text = "ca\u0301fe au lait"
        assertEquals(listOf("ca\u0301fe"), highlight(text, "cafe").marked())
        assertEquals(listOf("ca\u0301f"), highlight(text, "caf").marked())
    }

    @Test fun movingTheStartOffAnEmojiKeepsTheWindow() {
        val text = "a".repeat(105) + "\uD83D\uDE42" + " ".repeat(52) + "zz" + " ".repeat(300)
        val h = highlight(text, "zz", window = 160)
        assertTrue(h.text.length <= 160 + 2, "excerpt is ${h.text.length} long")
        assertEquals(listOf("zz"), h.marked())
    }

    @Test fun aJoinerMarkSeparatesWords() {
        // U+034F is a mark the index splits on, unlike an accent.
        assertEquals(listOf("cd"), highlight("ab\u034Fcd", "cd").marked())
    }

    @Test fun deseretFoldsCase() {
        assertEquals(listOf("\uD801\uDC00b"), highlight("\uD801\uDC00bc", "\uD801\uDC28b").marked())
    }

    @Test fun lettersOutsideTheBmpAreLetters() {
        assertEquals(listOf("\uD801\uDC00b"), highlight("\uD801\uDC00bc", "\uD801\uDC00b").marked())
        assertEquals(listOf("\uD840\uDC00"), highlight("x \uD840\uDC00 y", "\uD840\uDC00").marked())
    }

    private fun fold(c: Char) = foldCodePoint(c.code).toChar()

    @Test fun foldsLatinAccents() {
        val from = "ÀÁÂÃÄÅÇÈÉÊËÌÍÎÏÑÒÓÔÕÖÙÚÛÜÝàáâãäåçèéêëìíîïñòóôõöùúûüýÿĀāĂăĄąĆćĈĉĊċČčĎďĒēĔĕĖėĘęĚěĜ" +
            "ĝĞğĠġĢģĤĥĨĩĪīĬĭĮįĴĵĶķĹĺĻļĽľŃńŅņŇňŌōŎŏŐőŔŕŖŗŘřŚśŜŝŞşŠšŢţŤťŨũŪūŬŭŮůŰűŲųŴŵŶŷŸŹźŻżŽž"
        val to = "aaaaaaceeeeiiiinooooouuuuyaaaaaaceeeeiiiinooooouuuuyyaaaaaaccccccccddeeeeeeeeeeg" +
            "ggggggghhiiiiiiiijjkkllllllnnnnnnoooooorrrrrrssssssssttttuuuuuuuuuuuuwwyyyzzzzzz"
        assertEquals(to, from.map(::fold).joinToString(""))
        assertEquals('a', fold('A'))
        assertEquals('7', fold('7'))
    }

    // Excerpts on rendered tokens (#129): search rows look like timeline rows.
    private val names = mapOf("noor" to "Noor Haddad")

    @Test fun aMatchInsideATokenMarksTheWholeToken() {
        val h = highlightRendered("Lunch with @noor", "noor", names)
        assertEquals("Lunch with Noor Haddad", h.text)
        assertEquals(listOf(11..21), h.ranges)
        assertEquals(listOf(11..21 to TokenKind.PERSON), h.tokens.map { it.range to it.kind })
    }

    @Test fun aWordOfTheShownNameMarksThePersonToken() {
        for (typed in listOf("haddad", "Had", "\"noor haddad\"")) {
            val h = highlightRendered("Lunch with @noor", typed, names)
            assertEquals(listOf(11..21), h.ranges, typed)
        }
        // A name the query doesn't touch stays unmarked.
        assertEquals(emptyList(), highlightRendered("Lunch with @noor", "lunchbox", names).ranges)
    }

    @Test fun plainMatchesMapAcrossTokens() {
        val h = highlightRendered("walked ~park then +work", "then", names)
        assertEquals("walked park then work", h.text)
        assertEquals(listOf("then"), h.marked())
    }

    /** A related entry (#73) starts at its closest part, marks nothing, and never starts inside a name. */
    @Test fun aRelatedEntryStartsAtItsClosestPart() {
        val names = mapOf("mira" to "Mira Calder")
        val raw = "Lunch was fine. ".repeat(20) + "@mira drove me home in the storm."
        val shown = raw.replace("@mira", "Mira Calder")
        val at = shown.indexOf("Mira")
        for (from in listOf(at, at + 5)) {
            val cut = partRendered(raw, from..shown.lastIndex, names)
            assertEquals("…Mira Calder drove me home in the storm.", cut.text)
            assertEquals(emptyList(), cut.ranges)
            assertEquals(1..11, cut.tokens.single().range)
        }
        assertEquals("Mira Calder waved", partRendered("@mira waved", 12..16, names).text)
        assertTrue(partRendered(raw, 9_000..9_100, names).text.startsWith("Lunch"))
    }

    @Test fun anExcerptNeverStartsInsideAToken() {
        // The first match lies far in, so the window starts a third of a window before it: here,
        // inside "@noor"'s rendered name, which moves back to the token's start.
        val raw = "a".repeat(200) + " @noor " + "b".repeat(30) + " target " + "c".repeat(200)
        val h = highlightRendered(raw, "target", names, window = 120)
        assertEquals("…Noor Haddad", h.text.substring(0, 12))
        assertEquals(listOf(1..11 to TokenKind.PERSON), h.tokens.map { it.range to it.kind })
        assertEquals(listOf("target"), h.marked())
    }
}

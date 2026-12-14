package com.lattice.core.data.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HighlightTest {
    private fun Highlighted.marked(): List<String> = ranges.map { text.substring(it) }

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

    @Test fun foldsLatinAccents() {
        val from = "ÀÁÂÃÄÅÇÈÉÊËÌÍÎÏÑÒÓÔÕÖÙÚÛÜÝàáâãäåçèéêëìíîïñòóôõöùúûüýÿĀāĂăĄąĆćĈĉĊċČčĎďĒēĔĕĖėĘęĚěĜĝĞğĠġĢģĤĥĨĩĪīĬĭĮįĴĵĶķĹĺĻļĽľŃńŅņŇňŌōŎŏŐőŔŕŖŗŘřŚśŜŝŞşŠšŢţŤťŨũŪūŬŭŮůŰűŲųŴŵŶŷŸŹźŻżŽž"
        val to = "aaaaaaceeeeiiiinooooouuuuyaaaaaaceeeeiiiinooooouuuuyyaaaaaaccccccccddeeeeeeeeeegggggggghhiiiiiiiijjkkllllllnnnnnnoooooorrrrrrssssssssttttuuuuuuuuuuuuwwyyyzzzzzz"
        assertEquals(to, from.map(::foldForSearch).joinToString(""))
        assertEquals('a', foldForSearch('A'))
        assertEquals('7', foldForSearch('7'))
    }
}

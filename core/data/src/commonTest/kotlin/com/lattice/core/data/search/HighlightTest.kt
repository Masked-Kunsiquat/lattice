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

    @Test fun foldsLatinAccents() {
        val from = "ÀÁÂÃÄÅÇÈÉÊËÌÍÎÏÑÒÓÔÕÖÙÚÛÜÝàáâãäåçèéêëìíîïñòóôõöùúûüýÿĀāĂăĄąĆćĈĉĊċČčĎďĒēĔĕĖėĘęĚěĜĝĞğĠġĢģĤĥĨĩĪīĬĭĮįĴĵĶķĹĺĻļĽľŃńŅņŇňŌōŎŏŐőŔŕŖŗŘřŚśŜŝŞşŠšŢţŤťŨũŪūŬŭŮůŰűŲųŴŵŶŷŸŹźŻżŽž"
        val to = "aaaaaaceeeeiiiinooooouuuuyaaaaaaceeeeiiiinooooouuuuyyaaaaaaccccccccddeeeeeeeeeegggggggghhiiiiiiiijjkkllllllnnnnnnoooooorrrrrrssssssssttttuuuuuuuuuuuuwwyyyzzzzzz"
        assertEquals(to, from.map(::foldForSearch).joinToString(""))
        assertEquals('a', foldForSearch('A'))
        assertEquals('7', foldForSearch('7'))
    }
}

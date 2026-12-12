package com.lattice.core.data.daylio

import com.lattice.core.data.repository.isTokenName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DaylioTextTest {
    @Test
    fun brAndBlockEndsBecomeNewlines() {
        assertEquals("a\nb\nc\nd", daylioNoteToPlain("a<br>b<br/>c</p><p>d"))
    }

    @Test
    fun tagsDroppedEntitiesDecoded() {
        assertEquals("x & <y> 'z'", daylioNoteToPlain("<b>x</b> &amp; &lt;y&gt; &#39;z&#39;"))
        assertEquals("é ü", daylioNoteToPlain("&#233; &#xFC;"))
    }

    @Test
    fun onlyMarkupIsEmpty() {
        assertEquals("", daylioNoteToPlain("<p> </p><br>"))
    }

    @Test
    fun tokenNames() {
        assertEquals("fast_food", tokenName("Fast Food"))
        assertEquals("movies_tv", tokenName("movies & tv"))
        assertEquals("didn_t_eat_much", tokenName("didn't eat much"))
        assertEquals("activity", tokenName("!!!"))
        listOf("Fast Food", "movies & tv", "didn't eat much", "!!!", "Ünïcode café").forEach {
            assertTrue(isTokenName(tokenName(it)), it)
        }
    }

    @Test
    fun sleepHoursRanges() {
        assertEquals(2.5, sleepHours("1-4 hours"))
        assertEquals(7.0, sleepHours("6-8 hours"))
        assertEquals(8.5, sleepHours(" 8 - 9 Hours "))
        assertEquals(10.0, sleepHours("10+ hours"))
        assertNull(sleepHours("nap"))
    }

    @Test
    fun importedNoteLayout() {
        assertEquals("T\nn\n+road_trip ~park", importedNote("T", "<b>n</b>", listOf("+road_trip", "~park")))
        assertEquals("", importedNote(null, null, emptyList()))
        assertEquals("only", importedNote(" ", "only", emptyList()))
    }

    @Test
    fun tokenNamesUseOnlyCharsTheParserAccepts() {
        val name = tokenName("\uD801\uDC00 walk") // a letter outside the BMP, then a word
        assertTrue(name.all { it.isLetterOrDigit() || it == '_' }, name)
        assertEquals("walk", name)
    }

    @Test
    fun manyUnclosedTagsAreStrippedInLinearTime() {
        val note = "<".repeat(200_000) + "end"
        val elapsed = kotlin.time.measureTime { assertEquals(note, daylioNoteToPlain(note)) }
        assertTrue(elapsed.inWholeMilliseconds < 2_000, "took $elapsed")
        assertEquals("a b<c", daylioNoteToPlain("a <i>b</i><c"))
    }
}

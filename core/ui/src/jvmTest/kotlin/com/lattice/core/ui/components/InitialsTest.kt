package com.lattice.core.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals

class InitialsTest {
    /** The first letter of the first two words, uppercased; "?" when there is no letter (#129). */
    @Test fun initialsTakeTheFirstTwoWords() {
        assertEquals("SL", initialsOf("Sam Lee"))
        assertEquals("S", initialsOf("sam"))
        assertEquals("AM", initialsOf("  Ana  María  Ruiz "))
        assertEquals("É", initialsOf("émile"))
        assertEquals("JS", initialsOf("@jo smith"))
        assertEquals("?", initialsOf("@@"))
        assertEquals("?", initialsOf(""))
    }

    /** A non-breaking space separates words like any other space (#138 review). */
    @Test fun anyWhitespaceSeparatesWords() {
        assertEquals("AM", initialsOf("Ana\u00A0María"))
        assertEquals("AM", initialsOf("Ana\u3000María"))
    }

    /** A CJK ideograph beyond U+FFFF is a whole letter, never half of one; an emoji is skipped (#138 review). */
    @Test fun aSupplementaryIdeographIsALetter() {
        assertEquals("\uD842\uDFB7", initialsOf("\uD842\uDFB7\u7530"))
        assertEquals("S", initialsOf("\uD83C\uDF38 Sam"))
        // A variation selector above U+FFFF (U+E0100) is a mark, never an initial.
        assertEquals("S", initialsOf("\uDB40\uDD00Sam"))
    }
}

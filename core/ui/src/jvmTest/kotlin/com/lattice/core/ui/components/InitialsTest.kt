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
}

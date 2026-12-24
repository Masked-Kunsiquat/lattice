package com.lattice.core.ui.components

import com.lattice.core.data.model.PersonSummary
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PersonMatchesTest {
    private val sam = PersonSummary(1, "Sam Lee", "slee", null)

    @Test
    fun matchesAHandlePrefix() {
        assertTrue(personMatches(sam, "sl"))
        assertTrue(personMatches(sam, "SLEE"))
    }

    @Test
    fun matchesANameWordPrefix() {
        assertTrue(personMatches(sam, "sam"))
        assertTrue(personMatches(sam, "le"))
        assertTrue(personMatches(sam, "LEE"))
    }

    @Test
    fun aMatchStartsAWord() {
        assertFalse(personMatches(sam, "am"))
        assertFalse(personMatches(sam, "ee"))
    }

    @Test
    fun emptyMatchesNothing() {
        assertFalse(personMatches(sam, ""))
    }
}

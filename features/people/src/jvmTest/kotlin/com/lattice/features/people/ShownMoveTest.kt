package com.lattice.features.people

import com.lattice.core.data.model.DetailCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A shown category's new place, as the full list's index `moveCategory` expects (#170). */
class ShownMoveTest {
    private val notes = DetailCategory(1, "Notes", "notes", 0, false)
    private val pets = DetailCategory(5, "Pets", null, 1, true)
    private val likes = DetailCategory(2, "Likes", "likes", 2, false)
    private val hobbies = DetailCategory(4, "Hobbies", null, 3, false)
    private val all = listOf(notes, pets, likes, hobbies)

    @Test fun upLandsRightBeforeTheRowItPassed() {
        // Without Hobbies the list is Notes, Pets, Likes: before Likes is index 2.
        assertEquals(2, fullIndexForShownMove(all, listOf(1, 4, 2), 4))
        assertEquals(0, fullIndexForShownMove(all, listOf(4, 1, 2), 4))
    }

    @Test fun downLandsRightAfterTheRowItPassed() {
        // Without Notes the list is Pets, Likes, Hobbies.
        assertEquals(3, fullIndexForShownMove(all, listOf(2, 4, 1), 1))
        // After Likes: Pets stays before Likes.
        assertEquals(2, fullIndexForShownMove(all, listOf(2, 1, 4), 1))
    }

    @Test fun anUnchangedOrderMovesNothing() {
        assertNull(fullIndexForShownMove(all, listOf(1, 2, 4), 4))
        assertNull(fullIndexForShownMove(all, listOf(1, 2, 4), 5))
    }

    @Test fun withNothingHiddenItIsTheShownIndex() {
        val shown = listOf(notes, likes.copy(sortOrder = 1), hobbies.copy(sortOrder = 2))
        assertEquals(1, fullIndexForShownMove(shown, listOf(2, 1, 4), 1))
        assertEquals(0, fullIndexForShownMove(shown, listOf(4, 1, 2), 4))
        assertEquals(2, fullIndexForShownMove(shown, listOf(2, 4, 1), 1))
    }
}

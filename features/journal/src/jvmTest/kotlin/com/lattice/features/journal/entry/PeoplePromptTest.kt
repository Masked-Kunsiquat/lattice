package com.lattice.features.journal.entry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class PeoplePromptTest {
    @Test fun claimingClearsOnlyThatHandleErrorAndIsIdempotent() {
        val prompt = PeoplePrompt(
            pending = setOf("jo", "al"),
            errors = mapOf("jo" to GENERIC_ADD_ERROR, "al" to GENERIC_ADD_ERROR),
        )

        val adding = prompt.beginAdd("jo")

        assertEquals(setOf("jo"), adding.adding)
        assertEquals(mapOf("al" to GENERIC_ADD_ERROR), adding.errors)
        assertSame(adding, adding.beginAdd("jo"))
    }

    @Test fun failureAndResolutionOnlyChangeTheTargetHandle() {
        val prompt = PeoplePrompt(pending = setOf("jo", "al"), adding = setOf("jo"))

        val failed = prompt.createFailed("jo", GENERIC_ADD_ERROR)
        assertEquals(emptySet(), failed.adding)
        assertEquals(mapOf("jo" to GENERIC_ADD_ERROR), failed.errors)
        assertEquals(setOf("jo", "al"), failed.pending)

        val resolved = failed.resolve("jo")
        assertEquals(setOf("al"), resolved.pending)
        assertEquals(emptyMap(), resolved.errors)
    }

    @Test fun skipAndDismissRespectAddsAndEmptyPrompts() {
        val busy = PeoplePrompt(pending = setOf("jo", "al"), adding = setOf("jo"))
        assertSame(busy, busy.skip("jo"))
        assertSame(busy, busy.dismiss())

        val ready = PeoplePrompt(pending = setOf("jo", "al"), errors = mapOf("jo" to GENERIC_ADD_ERROR))
        assertEquals(setOf("al"), ready.skip("jo").pending)
        assertEquals(PeoplePrompt(), ready.dismiss())
        val empty = PeoplePrompt()
        assertSame(empty, empty.dismiss())
    }
}

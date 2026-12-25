package com.lattice.core.data.model

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class PeopleSortTest {
    private fun person(id: Long, name: String, day: Int? = null) =
        PersonSummary(id, name, "p$id", lastWith = day?.let { LocalDate(2026, 12, it) })

    private val people = listOf(person(1, "zoe"), person(2, "Élise", 3), person(3, "Bo", 9), person(4, "dana", 3), person(5, "Ari"))

    private fun names(sort: PeopleSort) = sort.sort(people).map { it.displayName }

    @Test fun datesPutThoseNeverSeenLastBothWays() {
        assertEquals(listOf("Bo", "dana", "Élise", "Ari", "zoe"), names(PeopleSort.RECENT))
        assertEquals(listOf("dana", "Élise", "Bo", "Ari", "zoe"), names(PeopleSort.OLDEST))
    }

    @Test fun namesIgnoreCaseAndAccents() {
        assertEquals(listOf("Ari", "Bo", "dana", "Élise", "zoe"), names(PeopleSort.NAME_AZ))
        assertEquals(listOf("zoe", "Élise", "dana", "Bo", "Ari"), names(PeopleSort.NAME_ZA))
    }

    @Test fun anUnknownStoredNameIsTheDefault() {
        assertEquals(PeopleSort.RECENT, PeopleSort.ofName("SPARKLE"))
        assertEquals(PeopleSort.RECENT, PeopleSort.ofName(null))
        assertEquals(PeopleSort.OLDEST, PeopleSort.ofName("OLDEST"))
    }
}

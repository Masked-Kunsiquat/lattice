package com.lattice.features.journal.search

import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.mood.Face
import com.lattice.core.data.search.DateRange
import com.lattice.core.data.search.MoodRange
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.TrackerCondition
import com.lattice.core.data.search.TrackerTest
import com.lattice.features.journal.composed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.LocalDate

private val ANY_DAY = DateRange(LocalDate(2020, 1, 1), LocalDate(2030, 12, 31))
private val MOODY = MoodRange(Face.AWFUL, Face.GREAT)

class FilterEditsTest {
    private val sleep =
        TrackerEntity(id = 1, tag = "sleep", label = "Sleep", emoji = "😴", kind = TrackerKind.VALUE, unit = "h", onBoard = true, boardOrder = 0)
    private val coffee = TrackerEntity(id = 2, tag = "coffee", label = "Coffee", emoji = "☕", kind = TrackerKind.TOGGLE, onBoard = true, boardOrder = 1)
    private val today = LocalDate(2026, 12, 10)

    @Test fun togglingAPersonAddsEitherThenRemoves() {
        val once = SearchFilter().togglePerson(3)
        assertEquals(listOf(PersonFilter(3, PersonFilter.How.EITHER)), once.people)
        assertEquals(emptyList(), once.togglePerson(3).people)
    }

    @Test fun howChangesOnlyThatPerson() {
        val f = SearchFilter().togglePerson(3).togglePerson(4).withHow(4, PersonFilter.How.WITH)
        assertEquals(listOf(PersonFilter(3, PersonFilter.How.EITHER), PersonFilter(4, PersonFilter.How.WITH)), f.people)
    }

    @Test fun moodEnds() {
        assertEquals(MoodRange(Face.BAD, Face.GOOD), SearchFilter().withMoodEnd(Face.BAD, Face.GOOD).mood)
        assertEquals(MoodRange(Face.BAD, Face.BAD), SearchFilter().withMoodEnd(Face.BAD, null).mood)
        assertEquals(MoodRange(Face.GOOD, Face.GOOD), SearchFilter().withMoodEnd(null, Face.GOOD).mood)
        // Picked backwards: still from the lower face to the higher.
        assertEquals(MoodRange(Face.BAD, Face.GOOD), SearchFilter().withMoodEnd(Face.GOOD, Face.BAD).mood)
        assertNull(SearchFilter(mood = MoodRange(Face.BAD, Face.BAD)).withMoodEnd(null, null).mood)
    }

    @Test fun aTrackerConditionReplacesOneOnTheSameTracker() {
        val f = SearchFilter()
            .plusTracker(TrackerCondition(1, TrackerTest.AtLeast(6.0)))
            .plusTracker(TrackerCondition(2, TrackerTest.Had))
            .plusTracker(TrackerCondition(1, TrackerTest.Below(5.0)))
        assertEquals(listOf(TrackerCondition(2, TrackerTest.Had), TrackerCondition(1, TrackerTest.Below(5.0))), f.trackers)
        assertEquals(listOf(TrackerCondition(1, TrackerTest.Below(5.0))), f.minusTracker(2).trackers)
    }

    @Test fun placesAndContextsToggle() {
        val f = SearchFilter().togglePlace("park").toggleContext("work")
        assertEquals(setOf("park"), f.places)
        assertEquals(setOf("work"), f.contexts)
        assertEquals(emptySet(), f.togglePlace("park").places)
        assertEquals(emptySet(), f.toggleContext("work").contexts)
    }

    @Test fun clearingKeepsTheText() {
        val f = SearchFilter(text = "walk", mood = MOODY, places = setOf("park")).togglePerson(1)
        assertEquals(SearchFilter(text = "walk"), f.clearedKeepingText())
    }

    @Test fun amounts() {
        assertEquals(6.5, parseAmount("6,5"))
        assertEquals(6.5, parseAmount(" 6.5 "))
        assertEquals(3.0, parseAmount("3"))
        assertNull(parseAmount(""))
        assertNull(parseAmount("."))
        assertNull(parseAmount(","))
        assertNull(parseAmount("abc"))
        assertNull(parseAmount("-1"))
        assertNull(parseAmount("NaN"))
        // A grouping comma is not a decimal point: "1,000" must not search for 1.
        assertNull(parseAmount("1,000"))
        assertNull(parseAmount("1.000,5"))
        assertNull(parseAmount("1,000.5"))
        assertEquals(1.25, parseAmount("1,25"))
        // No one groups thousands after a 0: a three-digit fraction is still a decimal.
        assertEquals(0.125, parseAmount("0,125"))
        assertNull(parseAmount("12,500"))
    }

    @Test fun trackerChipLabels() {
        assertEquals("😴 Sleep at least 6", composed { trackerChipLabel(TrackerCondition(1, TrackerTest.AtLeast(6.0)), sleep) })
        assertEquals("😴 Sleep under 6.5", composed { trackerChipLabel(TrackerCondition(1, TrackerTest.Below(6.5)), sleep) })
        assertEquals("☕ Coffee", composed { trackerChipLabel(TrackerCondition(2, TrackerTest.Had), coffee) })
        assertEquals("No ☕ Coffee", composed { trackerChipLabel(TrackerCondition(2, TrackerTest.DidNotHave), coffee) })
        assertEquals("A tracker at least 2", composed { trackerChipLabel(TrackerCondition(9, TrackerTest.AtLeast(2.0)), null) })
    }

    @Test fun chipLabelsForPeopleAndDates() {
        val f = SearchFilter(
            people = listOf(PersonFilter(1, PersonFilter.How.WITH), PersonFilter(2, PersonFilter.How.MENTIONED), PersonFilter(3, PersonFilter.How.EITHER)),
            dates = DateRange(LocalDate(2026, 12, 4), today),
        )
        val labels = composed { chipsFor(f, emptyList(), emptyList(), today).map { it.label } }
        assertEquals(listOf("with Someone", "mentioned Someone", "Someone", "Last 7 days"), labels)
    }

    @Test fun trackerChipsComeAfterMood() {
        val f = SearchFilter(mood = MoodRange(Face.BAD, Face.GOOD), trackers = listOf(TrackerCondition(2, TrackerTest.Had)), dates = ANY_DAY)
        val chips = composed { chipsFor(f, emptyList(), listOf(sleep, coffee), today) }
        assertEquals(3, chips.size)
        assertEquals("☕ Coffee", chips[1].label)
        assertEquals(emptyList(), chips[1].without.trackers)
    }
}

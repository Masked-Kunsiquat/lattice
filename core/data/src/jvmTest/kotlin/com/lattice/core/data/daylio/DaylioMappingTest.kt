package com.lattice.core.data.daylio

import com.lattice.core.data.daylio.DaylioFixtures.document
import com.lattice.core.data.daylio.DaylioFixtures.entry
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DaylioMappingTest {
    private fun tracker(id: Long, tag: String, kind: TrackerKind, archived: Boolean = false, label: String = tag.replaceFirstChar { it.uppercase() }) =
        TrackerEntity(id = id, tag = tag, label = label, emoji = "x", kind = kind, onBoard = true, boardOrder = id.toInt(), archived = archived)

    private val sleep = tracker(1, "sleep", TrackerKind.VALUE)

    private fun tag(id: Long, name: String, group: Long = 1, state: Int = 0, order: Int = id.toInt()) =
        DaylioTag(id, name, group, order, state)

    private fun docUsing(vararg tags: DaylioTag) = document(
        tags = tags.toList(),
        entries = listOf(entry(1, 1_650_000_000_000L, tags = tags.map { it.id })),
    )

    @Test
    fun existingToggleMatchedByName() {
        val walk = tracker(5, "walk", TrackerKind.TOGGLE)
        val rows =
            defaultRows(
                docUsing(tag(10, "Walk"), tag(11, "Morning Walk")),
                listOf(sleep, walk, tracker(6, "morning_walk", TrackerKind.TOGGLE, label = "Stroll")),
            )
        assertEquals(ActivityChoice.ExistingTracker(5), rows[0].choice)
        assertEquals(ActivityChoice.ExistingTracker(6), rows[1].choice)
    }

    @Test
    fun countTrackerNameGetsDaylioLabelAndClash() {
        val coffee = tracker(7, "coffee", TrackerKind.COUNT)
        val row = defaultRows(docUsing(tag(10, "coffee")), listOf(sleep, coffee)).single()
        assertEquals(ActivityChoice.NewTracker, row.choice)
        assertEquals("Coffee", row.clashLabel)
        assertEquals("coffee (Daylio)", row.newTrackerLabel())
    }

    @Test
    fun aRowMatchingAToggleStillKnowsItsClash() {
        // Defaults to the toggle; switched to "New tracker" it must not make a second tracker with the same label.
        val walk = tracker(5, "walk", TrackerKind.TOGGLE)
        val row = defaultRows(docUsing(tag(10, "Walk")), listOf(sleep, walk)).single()
        assertEquals(ActivityChoice.ExistingTracker(5), row.choice)
        assertEquals(walk.label, row.clashLabel)
        assertEquals("Walk (Daylio)", row.copy(choice = ActivityChoice.NewTracker).newTrackerLabel())
    }

    @Test
    fun sleepRangeMapsToSleepHours() {
        val row = defaultRows(docUsing(tag(10, "6-8 hours")), listOf(sleep)).single()
        assertEquals(ActivityChoice.SleepHours(7.0), row.choice)
        assertNull(row.clashLabel)
    }

    @Test
    fun sleepRowsWithoutSleepTrackerBecomeNewTrackers() {
        val doc = docUsing(tag(10, "6-8 hours"))
        listOf(
            emptyList(),
            listOf(tracker(1, "sleep", TrackerKind.VALUE, archived = true)),
            listOf(tracker(1, "sleep", TrackerKind.TOGGLE)),
        ).forEach { trackers ->
            assertEquals(ActivityChoice.NewTracker, defaultRows(doc, trackers).single().choice)
        }
    }

    @Test
    fun unusedTagsHidden() {
        val doc = document(
            tags = listOf(tag(10, "used"), tag(11, "unused")),
            entries = listOf(entry(1, 1_650_000_000_000L, tags = listOf(10)), entry(2, 1_650_100_000_000L, tags = listOf(10))),
        )
        val row = defaultRows(doc, listOf(sleep)).single()
        assertEquals(10, row.tagId)
        assertEquals(2, row.uses)
    }

    @Test
    fun archivedFlagCarried() {
        val rows = defaultRows(docUsing(tag(10, "old", state = 1), tag(11, "new")), listOf(sleep))
        assertTrue(rows[0].archived)
        assertEquals(false, rows[1].archived)
    }

    @Test
    fun rowsFollowGroupThenTagOrder() {
        val doc = docUsing(tag(10, "b", group = 2, order = 1), tag(11, "a2", group = 1, order = 2), tag(12, "a1", group = 1, order = 1))
        assertEquals(listOf(12L, 11L, 10L), defaultRows(doc, listOf(sleep)).map { it.tagId })
    }

    @Test
    fun newTagsUniqueAgainstExistingAndEachOther() {
        val rows = defaultRows(docUsing(tag(10, "fast food"), tag(11, "fast-food")), listOf(sleep))
        assertIs<ActivityChoice.NewTracker>(rows[0].choice)
        assertEquals(mapOf(10L to "fast_food", 11L to "fast_food_2"), newTrackerTags(rows, setOf("sleep")))
        assertEquals(mapOf(10L to "fast_food_2", 11L to "fast_food_3"), newTrackerTags(rows, setOf("sleep", "fast_food")))
    }
}

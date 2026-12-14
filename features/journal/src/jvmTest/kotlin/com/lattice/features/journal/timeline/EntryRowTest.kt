package com.lattice.features.journal.timeline

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.search.Highlighted
import com.lattice.core.ui.theme.LatticeTheme
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class EntryRowTest {
    private val item = TimelineItem(
        id = 1, kind = EntryKind.ENTRY, occurredAt = Instant.parse("2026-12-03T09:30:00Z"), localDate = LocalDate(2026, 12, 3),
        mood = null, text = "Walked the dog by the river", trackers = emptyList(), withPeople = emptyList(), mentioned = emptyList(),
    )

    @Test fun showsTheDateWhenAsked() = runComposeUiTest {
        setContent { LatticeTheme { EntryRow(item, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, showDate = true) } }
        onNodeWithText("Thu 3 Dec 2026", substring = true).assertExists()
        onNodeWithText("09:30", substring = true).assertExists()
    }

    @Test fun theDateIsTheEntrysOwnDay() = runComposeUiTest {
        // Written late on the 3rd somewhere west of UTC: the stored day wins over the viewing zone's.
        val late = item.copy(occurredAt = Instant.parse("2026-12-04T03:00:00Z"), localDate = LocalDate(2026, 12, 3))
        setContent { LatticeTheme { EntryRow(late, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, showDate = true) } }
        onNodeWithText("Thu 3 Dec 2026", substring = true).assertExists()
    }

    @Test fun withoutTheDateItShowsOnlyTheTime() = runComposeUiTest {
        setContent { LatticeTheme { EntryRow(item, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}) } }
        onNodeWithText("09:30").assertExists()
        onNodeWithText("Dec 2026", substring = true).assertDoesNotExist()
    }

    @Test fun highlightedTextIsMarked() = runComposeUiTest {
        val excerpt = Highlighted("…the dog by the river", listOf(5..7))
        setContent { LatticeTheme { EntryRow(item, TimeZone.UTC, photo = { _, _, _ -> }, onClick = {}, text = excerpt) } }
        val shown = onNodeWithText("…the dog by the river", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.Text].single()
        assertEquals(listOf(5 to 8), shown.spanStyles.map { it.start to it.end })
    }
}

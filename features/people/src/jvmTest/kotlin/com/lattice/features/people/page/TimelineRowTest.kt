package com.lattice.features.people.page

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.mood.Mood
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate

/** A person's entry rows name the mood the face shows (#132). */
@OptIn(ExperimentalTestApi::class)
class TimelineRowTest {
    @Test fun aPersonsRowNamesTheMood() = runComposeUiTest {
        val item = TimelineItem(
            1,
            Instant.fromEpochMilliseconds(0),
            LocalDate(2026, 12, 4),
            Mood(0.5, null),
            "Walked",
            emptyList(),
            emptyList(),
            emptyList(),
        )
        setContent { LatticeTheme { TimelineRow(item, today = LocalDate(2026, 12, 5), onClick = {}) } }
        onNodeWithContentDescription("Good").assertExists()
    }
}

package com.lattice.features.people.page

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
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
    @Test fun aRowReadsLikeTheTimelines() = runComposeUiTest {
        val item = TimelineItem(
            1,
            Instant.fromEpochMilliseconds(0),
            LocalDate(2026, 12, 4),
            Mood(0.5, null),
            "Walked with @sam #coffee(2)",
            emptyList(),
            emptyList(),
            emptyList(),
        )
        setContent { LatticeTheme { TimelineRow(item, today = LocalDate(2026, 12, 5), names = mapOf("sam" to "Sam Lee"), onClick = {}) } }
        onNodeWithContentDescription("Good").assertExists()
        onNodeWithText("Walked with Sam Lee coffee 2").assertExists()
        onNodeWithText("Fri, Dec 4").assertExists()
    }
}

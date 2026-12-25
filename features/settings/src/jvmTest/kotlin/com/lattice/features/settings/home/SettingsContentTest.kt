package com.lattice.features.settings.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.settings.BackupSummary
import com.lattice.features.settings.SettingsContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

/** The Settings home (#168): three cards, live subtitles, a status line for backups, and the footer. */
@OptIn(ExperimentalTestApi::class)
class SettingsContentTest {
    private val today = LocalDate(2026, 12, 24)
    private val rowTags = listOf("board", "labels", "reminders", "suggestions", "data", "licences").map { "settings-row-$it" }
    private val kinds = listOf("good", "working", "attention", "problem")

    private fun ComposeUiTest.show(
        state: () -> SettingsHomeUiState,
        opened: MutableList<String> = mutableListOf(),
        licences: Boolean = true,
        fontScale: Float? = null,
    ) {
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (fontScale == null) density else Density(density.density, fontScale)) {
                LatticeTheme {
                    Box(if (fontScale == null) Modifier else Modifier.width(360.dp)) {
                        SettingsContent(
                            state(),
                            onTrackerBoard = { opened += "board" },
                            onLabelsAndCategories = { opened += "labels" },
                            onReminders = { opened += "reminders" },
                            onSuggestions = { opened += "suggestions" },
                            onData = { opened += "data" },
                            onLicences = if (licences) ({ opened += "licences" }) else null,
                        )
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.statusIcons(kind: String) = onAllNodesWithTag("status-icon-$kind", useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun staticSubtitlesUntilRead() = runComposeUiTest {
        show({ SettingsHomeUiState(today) })
        for (text in listOf(
            "Add, edit, reorder and archive trackers",
            "Relationship labels and detail categories",
            "Daily digest and check-in reminder",
            "Detail suggestions from entries, on this phone",
            "Export or import everything",
            "The libraries Lattice is built with",
        )) {
            onNodeWithText(text).assertExists()
        }
        for (title in listOf(
            "Your journal",
            "Reminders & suggestions",
            "Data",
            "Tracker board",
            "Labels & categories",
            "Reminders",
            "Suggestions",
            "Backup & restore",
        )) {
            onNodeWithText(title).assertExists()
        }
    }

    @Test fun liveSubtitles() = runComposeUiTest {
        show({
            SettingsHomeUiState(
                today,
                boardCount = 12,
                labels = LabelsSummary(listOf("Family", "Friend", "Work"), more = true),
                categoryCount = 4,
                reminders = RemindersSummary(1140, LocalDate(2026, 12, 29), 1260),
                suggestionsOn = true,
            )
        })
        for (text in listOf("12 on the board", "Family, Friend, Work… · 4 categories", "Digest paused until Dec 29 · Check-in 9:00 PM", "On")) {
            onNodeWithText(text).assertExists()
        }
    }

    /** The labels row (#170) shows whichever part is read; the static line only while neither is. */
    @Test fun eitherPartAlone() = runComposeUiTest {
        var state by mutableStateOf(SettingsHomeUiState(today, categoryCount = 4))
        show({ state })
        onNodeWithTag("settings-row-labels").assert(hasText("4 categories"))
        state = SettingsHomeUiState(today, labels = LabelsSummary(listOf("Family", "Friend", "Work"), more = false))
        onNodeWithTag("settings-row-labels").assert(hasText("Family, Friend, Work"))
        state = SettingsHomeUiState(today, labels = LabelsSummary(listOf("Family", "Friend", "Work"), more = false), categoryCount = 4)
        onNodeWithTag("settings-row-labels").assert(hasText("Family, Friend, Work · 4 categories"))
    }

    @Test fun reminderWordings() = runComposeUiTest {
        var reminders by mutableStateOf(RemindersSummary(null, null, null))
        show({
            SettingsHomeUiState(today, reminders = reminders, suggestionsOn = false, categoryCount = 1, labels = LabelsSummary(listOf("Family"), more = false))
        })
        onNodeWithTag("settings-row-reminders").assert(hasText("Off"))
        onNodeWithTag("settings-row-suggestions").assert(hasText("Off"))
        onNodeWithText("Family · 1 category").assertExists()
        reminders = RemindersSummary(1140, null, null)
        onNodeWithText("Digest 7:00 PM · Check-in off").assertExists()
        reminders = RemindersSummary(null, null, 1260)
        onNodeWithText("Digest off · Check-in 9:00 PM").assertExists()
        // Another year's date carries its year.
        reminders = RemindersSummary(1140, LocalDate(2027, 1, 2), null)
        onNodeWithText("Digest paused until Jan 2, 2027 · Check-in off").assertExists()
    }

    @Test fun eachBackupStateHasItsKind() = runComposeUiTest {
        val day = LocalDateTime(2026, 12, 21, 9, 0)
        val cases = listOf(
            Triple(BackupSummary.FolderLost, "Backup folder lost", "problem"),
            Triple(BackupSummary.Stopped(day, null), "Backups stopped", "problem"),
            Triple(BackupSummary.LastTryFailed(day, day), "Last backup Dec 21 · the last try failed", "attention"),
            Triple(BackupSummary.LastTryFailed(null, day), "The last backup try failed", "attention"),
            Triple(BackupSummary.PhotosLeftOut(day, 3), "Last backup Dec 21 · 3 photos left out", "attention"),
            Triple(BackupSummary.PhotosLeftOut(day, 1), "Last backup Dec 21 · 1 photo left out", "attention"),
            Triple(BackupSummary.Ok(day), "Last backup Dec 21", "good"),
            Triple(BackupSummary.FirstSoon, "Automatic backups on · first one soon", null),
            Triple(BackupSummary.Off, "Automatic backups off", null),
        )
        var backup by mutableStateOf<BackupSummary?>(null)
        show({ SettingsHomeUiState(today, backup = backup) })
        for ((summary, text, kind) in cases) {
            backup = summary
            waitForIdle()
            // One row, read as its title and its state together.
            onNodeWithTag("settings-row-data").assert(hasText("Backup & restore")).assert(hasText(text))
            for (k in kinds) assertEquals(if (k == kind) 1 else 0, statusIcons(k), "$summary: $k")
        }
    }

    @Test fun theVersionLineFollowsAppInfo() = runComposeUiTest {
        var version by mutableStateOf<String?>("0.4.0")
        show({ SettingsHomeUiState(today, version = version) })
        onNodeWithTag("settings-version").assert(hasText("Lattice 0.4.0"))
        onNodeWithText("Everything stays on this phone.").assertExists()
        version = null
        onNodeWithTag("settings-version").assertDoesNotExist()
        onNodeWithText("Everything stays on this phone.").assertExists()
    }

    /** The mood faces row (#132): third under "Your journal", named after the style, hidden where the choice isn't stored. */
    @Test fun theFacesRowNamesTheStyle() = runComposeUiTest {
        var style by mutableStateOf<MoodFaceStyle?>(MoodFaceStyle.LINE)
        setContent {
            LatticeTheme { SettingsContent(SettingsHomeUiState(today, moodFaces = style), {}, {}, {}, {}, {}, onLicences = null, onMoodFaces = {}) }
        }
        onNodeWithTag("settings-row-faces").assert(hasText("Mood faces")).assert(hasText("Line"))
        style = null
        onNodeWithTag("settings-row-faces").assert(hasText("How the five mood faces look"))
    }

    @Test fun theFacesRowHidesWhereUnbound() = runComposeUiTest {
        var bound by mutableStateOf(true)
        var opened = 0
        setContent {
            LatticeTheme {
                SettingsContent(SettingsHomeUiState(today), {}, {}, {}, {}, {}, onLicences = null, onMoodFaces = if (bound) ({ opened++ }) else null)
            }
        }
        onNodeWithTag("settings-row-faces").performClick()
        assertEquals(1, opened)
        bound = false
        onNodeWithTag("settings-row-faces").assertDoesNotExist()
    }

    @Test fun licencesRowOnlyWhenBound() = runComposeUiTest {
        var bound by mutableStateOf(true)
        setContent {
            LatticeTheme {
                SettingsContent(SettingsHomeUiState(today), {}, {}, {}, {}, {}, onLicences = if (bound) ({}) else null)
            }
        }
        onNodeWithTag("settings-row-licences").assert(hasText("Open-source licences"))
        bound = false
        onNodeWithTag("settings-row-licences").assertDoesNotExist()
    }

    @Test fun eachRowOpensItsPage() = runComposeUiTest {
        val opened = mutableListOf<String>()
        show({ SettingsHomeUiState(today) }, opened)
        for (tag in rowTags) onNodeWithTag(tag).performScrollTo().performClick()
        assertEquals(listOf("board", "labels", "reminders", "suggestions", "data", "licences"), opened)
    }

    /** Large text on a narrow phone: a long subtitle wraps; the › keeps its place inside the row. */
    @Test fun rowsKeepTheirChevronWithLargeText() = runComposeUiTest {
        show(
            {
                SettingsHomeUiState(
                    today,
                    boardCount = 12,
                    labels = LabelsSummary(listOf("Grandparents", "Climbing partners", "Neighbours"), more = true),
                    categoryCount = 4,
                    reminders = RemindersSummary(1140, LocalDate(2026, 12, 29), 1260),
                    suggestionsOn = true,
                    backup = BackupSummary.PhotosLeftOut(LocalDateTime(2026, 12, 21, 9, 0), 3),
                )
            },
            fontScale = 2f,
        )
        assertEquals(rowTags.size, onAllNodesWithTag("settings-row-chevron", useUnmergedTree = true).fetchSemanticsNodes().size)
        for ((i, tag) in rowTags.withIndex()) {
            // Bounds are clipped to the scrolled viewport: bring the row into view first.
            val row = onNodeWithTag(tag).performScrollTo().fetchSemanticsNode().boundsInRoot
            val b = onAllNodesWithTag("settings-row-chevron", useUnmergedTree = true)[i].fetchSemanticsNode().boundsInRoot
            assertTrue(b.width > 0f && b.right <= row.right && b.left >= row.left, "$tag's chevron is squeezed: $b in $row")
        }
    }
}

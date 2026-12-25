package com.lattice.features.journal.checkin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

@OptIn(ExperimentalTestApi::class)
class CheckInContentTest {
    private val now = LocalDateTime(2026, 12, 21, 17, 30)
    private val today = LocalDate(2026, 12, 21)

    private fun ComposeUiTest.show(
        state: () -> CheckInUiState,
        onFace: (Face) -> Unit = {},
        onToggleWith: (Long) -> Unit = {},
        onPickPeople: (List<Long>) -> Unit = {},
        onMode: (Long, ContactMode?) -> Unit = { _, _ -> },
        onClose: () -> Unit = {},
        onDelete: () -> Unit = {},
    ) = setContent {
        LatticeTheme {
            CheckInContent(
                state = state(), now = now, today = today,
                onFace = onFace, onEnergy = {}, onTapTracker = {}, onResetTracker = {},
                onTrackerValue = { _, _ -> }, onToggleWith = onToggleWith, onMode = onMode, onNote = {},
                onAddPhotos = null, onRemovePhoto = {}, onSave = {}, onClose = onClose, onPickPeople = onPickPeople,
                onDelete = onDelete,
            )
        }
    }

    @Test fun moodQuestionIsTheOnlyStepUntilFaceAndSaveIsPinnedDisabled() = runComposeUiTest {
        var state by mutableStateOf(CheckInUiState())
        show({ state }, onFace = { state = state.copy(face = it, canSave = true) })
        onNodeWithText("How are you?").assertExists()
        onNodeWithText("What did today hold?").assertDoesNotExist()
        onNodeWithTag("checkin-save").assertIsNotEnabled()
        onNodeWithContentDescription("How are you?: Good").performClick()
        onNodeWithText("Who were you with?").assertExists()
        onNodeWithTag("checkin-save").assertIsEnabled()
    }

    @Test fun aCheckInOpenedWithAFaceSkipsTheQuestion() = runComposeUiTest {
        show({ CheckInUiState(face = Face.GREAT, canSave = true) })
        onNodeWithText("Who were you with?").assertExists()
        onNodeWithTag("checkin-save").assertIsEnabled()
    }

    @Test fun moreTrackersExpandInPlace() = runComposeUiTest {
        val board = (1L..8L).map { id ->
            BoardTracker(id, "•", "Tracker $id", TrackerKind.TOGGLE, null, false, 0, null)
        }
        show({ CheckInUiState(face = Face.GOOD, board = board) })
        onNodeWithTag("tracker-7").assertExists()
        onNodeWithTag("tracker-8").assertDoesNotExist()
        onNodeWithText("1 more tracker").assertExists()
        onNodeWithTag("tracker-more").performClick()
        onNodeWithTag("tracker-8").assertExists()
        onNodeWithTag("tracker-more").assertDoesNotExist()
    }

    @Test fun aHiddenTrackerHoldingATapShowsEveryTracker() = runComposeUiTest {
        val board = (1L..8L).map { id ->
            BoardTracker(id, "•", "Tracker $id", TrackerKind.TOGGLE, null, active = id == 8L, count = 0, value = null)
        }
        show({ CheckInUiState(face = Face.GOOD, board = board) })
        onNodeWithTag("tracker-8").assertExists()
        onNodeWithTag("tracker-more").assertDoesNotExist()
    }

    @Test fun someoneElseOpensThePickerWithThoseMarked() = runComposeUiTest {
        var asked: List<Long>? = null
        val people = listOf(PersonChip(4, "Dana Lee", selected = true, mode = null), PersonChip(5, "Ari", selected = false, mode = null))
        show({ CheckInUiState(face = Face.GOOD, people = people) }, onPickPeople = { asked = it })
        onNodeWithTag("people-open-picker").performScrollTo().performClick()
        assertEquals(listOf(4L), asked)
    }

    /** Opened before an edit is read, it would show no one ticked and Done would unmark them all (CodeRabbit, #200). */
    @Test fun thePickerWaitsForAnEditToBeRead() = runComposeUiTest {
        var state by mutableStateOf(CheckInUiState(editing = true, timeEditable = false))
        show({ state })
        onNodeWithTag("people-open-picker").assertIsNotEnabled()
        state = state.copy(timeEditable = true)
        onNodeWithTag("people-open-picker").assertIsEnabled()
    }

    /** #199: only marked people get a row; each mode is named with its person, and a second tap clears it. */
    @Test fun aMarkedPersonsContactModeIsChosenAndCleared() = runComposeUiTest {
        var dana by mutableStateOf(PersonChip(4, "Dana Lee", selected = true, mode = null))
        show(
            { CheckInUiState(face = Face.GOOD, people = listOf(dana, PersonChip(5, "Ari", selected = false, mode = null))) },
            onMode = { id, mode ->
                assertEquals(4L, id)
                dana = dana.copy(mode = mode)
            },
        )
        onNodeWithTag("with-5").assertDoesNotExist()
        onNodeWithText("Call").assertDoesNotExist()
        onNodeWithContentDescription("Dana Lee: Call").performScrollTo().assertIsOff().performClick()
        onNodeWithContentDescription("Dana Lee: Call").assertIsOn()
        onNodeWithText("Call").assertExists()
        onNodeWithContentDescription("Dana Lee: Call").performClick()
        assertEquals(null, dana.mode)
    }

    @Test fun aPickedButUnmarkedChipIsNotAnExtra() = runComposeUiTest {
        var closed = 0
        show(
            { CheckInUiState(face = Face.GOOD, people = listOf(PersonChip(4, "Dana Lee", selected = false, mode = null))) },
            onClose = { closed++ },
        )
        onNodeWithTag("checkin-close").performClick()
        assertEquals(1, closed)
        onNodeWithText("Discard this check-in?").assertDoesNotExist()
    }

    @Test fun closeWithOnlyAFaceLeavesAtOnce() = runComposeUiTest {
        var closed = 0
        show({ CheckInUiState(face = Face.GOOD) }, onClose = { closed++ })
        onNodeWithTag("checkin-close").performClick()
        assertEquals(1, closed)
        onNodeWithText("Discard this check-in?").assertDoesNotExist()
    }

    @Test fun closeWhilePhotosAreStillBeingAddedAsksFirst() = runComposeUiTest {
        show({ CheckInUiState(face = Face.GOOD, addingPhotos = true) })
        onNodeWithTag("checkin-close").performClick()
        onNodeWithText("Discard this check-in?").assertExists()
    }

    @Test fun anErrorShowsEvenWithoutAFace() = runComposeUiTest {
        show({ CheckInUiState(error = UiText.Raw("Couldn't check that save"), canSave = true) })
        onNodeWithText("How are you?").assertExists()
        onNodeWithTag("checkin-error").assertExists()
        onNodeWithTag("checkin-save").assertIsEnabled()
    }

    @Test fun closeWithSomethingEnteredAsksFirst() = runComposeUiTest {
        var closed = 0
        show({ CheckInUiState(face = Face.GOOD, energy = EnergyStep.HIGH) }, onClose = { closed++ })
        onNodeWithTag("checkin-close").performClick()
        onNodeWithText("Discard this check-in?").assertExists()
        onNodeWithTag("confirm-cancel").performClick()
        assertEquals(0, closed)
        onNodeWithTag("checkin-close").performClick()
        onNodeWithTag("confirm-delete").performClick()
        assertEquals(1, closed)
    }

    private val seeded = PersonChip(4, "Dana Lee", selected = true, mode = null)

    @Test fun closeWithOnlyTheSeededPersonLeavesAtOnce() = runComposeUiTest {
        var closed = 0
        show({ CheckInUiState(people = listOf(seeded), seededWith = 4) }, onClose = { closed++ })
        onNodeWithTag("checkin-close").performClick()
        assertEquals(1, closed)
        onNodeWithText("Discard this check-in?").assertDoesNotExist()
    }

    @Test fun closeWithOnlyTheSeededPersonAndAFaceLeavesAtOnce() = runComposeUiTest {
        var closed = 0
        show({ CheckInUiState(face = Face.GOOD, people = listOf(seeded), seededWith = 4) }, onClose = { closed++ })
        onNodeWithTag("checkin-close").performClick()
        assertEquals(1, closed)
        onNodeWithText("Discard this check-in?").assertDoesNotExist()
    }

    @Test fun closeWithTheSeedChangedAsksFirst() = runComposeUiTest {
        show({ CheckInUiState(face = Face.GOOD, people = listOf(seeded.copy(mode = ContactMode.IN_PERSON)), seededWith = 4) })
        onNodeWithTag("checkin-close").performClick()
        onNodeWithText("Discard this check-in?").assertExists()
    }

    @Test fun closeWithTheSeedAndASecondPersonAsksFirst() = runComposeUiTest {
        val second = PersonChip(5, "Eli Roe", selected = true, mode = null)
        show({ CheckInUiState(face = Face.GOOD, people = listOf(seeded, second), seededWith = 4) })
        onNodeWithTag("checkin-close").performClick()
        onNodeWithText("Discard this check-in?").assertExists()
    }

    // --- Date and time, and an edit's Close and Delete (#162) ---

    @Test fun theHeaderShowsDateAndTimeChipsAndNoMenuForANewCheckIn() = runComposeUiTest {
        show({ CheckInUiState(face = Face.GOOD) })
        onNodeWithTag("entry-date").assertTextContains("Mon 21 Dec")
        onNodeWithTag("entry-time").assertTextContains("17:30")
        onNodeWithTag("checkin-more").assertDoesNotExist()
    }

    @Test fun aChosenTimeShowsInTheChips() = runComposeUiTest {
        show({ CheckInUiState(face = Face.GOOD, occurredAt = Instant.parse("2026-12-20T21:05:00Z")) })
        onNodeWithTag("entry-date").assertTextContains("Sun 20 Dec")
        onNodeWithTag("entry-time").assertTextContains("21:05")
    }

    @Test fun aMovedTimeIsAnExtra() = runComposeUiTest {
        show({ CheckInUiState(face = Face.GOOD, occurredAt = Instant.parse("2026-12-20T21:05:00Z")) })
        onNodeWithTag("checkin-close").performClick()
        onNodeWithText("Discard this check-in?").assertExists()
    }

    @Test fun anEditDeletesBehindAConfirm() = runComposeUiTest {
        var deleted = 0
        show({ CheckInUiState(face = Face.GOOD, editing = true) }, onDelete = { deleted++ })
        onNodeWithTag("checkin-more").performClick()
        onNodeWithTag("checkin-delete").performClick()
        onNodeWithText("Delete this check-in?").assertExists()
        onNodeWithTag("confirm-cancel").performClick()
        assertEquals(0, deleted)
        onNodeWithTag("checkin-more").performClick()
        onNodeWithTag("checkin-delete").performClick()
        onNodeWithTag("confirm-delete").performClick()
        assertEquals(1, deleted)
    }

    @Test fun closingAnUnchangedEditLeavesAtOnce() = runComposeUiTest {
        var closed = 0
        // Everything set, as an edit is: only a change asks.
        show({ CheckInUiState(face = Face.GOOD, energy = EnergyStep.LOW, note = "kept", editing = true, changed = false) }, onClose = { closed++ })
        onNodeWithTag("checkin-close").performClick()
        assertEquals(1, closed)
        onNodeWithText("Discard changes?").assertDoesNotExist()
    }

    @Test fun closingAChangedEditAsksToDiscardChanges() = runComposeUiTest {
        var closed = 0
        show({ CheckInUiState(face = Face.GOOD, editing = true, changed = true) }, onClose = { closed++ })
        onNodeWithTag("checkin-close").performClick()
        onNodeWithText("Discard changes?").assertExists()
        onNodeWithText("Discard this check-in?").assertDoesNotExist()
        onNodeWithTag("confirm-delete").performClick()
        assertEquals(1, closed)
    }

    @Test fun anEditBeingReadShowsThePageNotTheQuestion() = runComposeUiTest {
        show({ CheckInUiState(editing = true, timeEditable = false) })
        onNodeWithText("Who were you with?").assertExists()
        onNodeWithTag("entry-date").assertIsNotEnabled()
    }
}

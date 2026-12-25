package com.lattice.features.people.page

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runComposeUiTest
import com.lattice.core.data.model.CategoryDetails
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.repository.StayInTouchView
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.people.PersonEditDialog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDate

/**
 * While a dialog's save runs, nothing in it can change and Save can't be tapped again: a change
 * made then would be dropped when the save closes the dialog (#139). Cancel still works.
 */
@OptIn(ExperimentalTestApi::class)
class DialogSavingTest {
    private fun SemanticsNodeInteraction.assertTakesNoText() = assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))

    private fun ComposeUiTest.dialog(content: @androidx.compose.runtime.Composable () -> Unit) = setContent { LatticeTheme { content() } }

    @Test fun aDetailWaits() = runComposeUiTest {
        dialog {
            DetailDialog("Edit", listOf(NOTES, LIKES), NOTES.id, "New job", null, { _, _ -> }, {}, {}, saving = true)
        }
        onNodeWithTag("detail-text").assertTakesNoText()
        onNodeWithText("Likes").assertIsNotEnabled()
        onNodeWithText("Save").assertIsNotEnabled()
        onNodeWithText("Cancel").assertIsEnabled()
    }

    @Test fun aDateWaits() = runComposeUiTest {
        dialog { DateDialog(null, 3, null, { _, _, _, _, _, _ -> }, null, {}, saving = true) }
        onNodeWithTag("date-label").assertTakesNoText()
        onNodeWithTag("date-day").assertTakesNoText()
        onNodeWithTag("date-month").assertIsNotEnabled()
        onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test fun aGiftWaits() = runComposeUiTest {
        dialog { GiftDialog("Sam", null, TODAY, null, null, { _, _, _, _, _ -> }, null, {}, saving = true) }
        onNodeWithTag("gift-text").assertTakesNoText()
        onNodeWithTag("gift-occasion").assertTakesNoText()
        onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test fun labelsWait() = runComposeUiTest {
        dialog { LabelsDialog(listOf(FAMILY, FRIEND), emptySet(), null, {}, {}, {}, saving = true) }
        onNodeWithTag("label-chip-${FAMILY.id}").assertIsNotEnabled()
        onNodeWithTag("labels-save").assertIsNotEnabled()
    }

    @Test fun aLinkWaits() = runComposeUiTest {
        dialog { LinkDialog("Sam", emptyList(), PersonLinkView(1, 2, "Jo", "mom", "child"), null, { _, _, _ -> }, {}, saving = true) }
        onNodeWithTag("link-other-is").assertTakesNoText()
        onNodeWithTag("link-person-is").assertTakesNoText()
        onNodeWithTag("link-save").assertIsNotEnabled()
    }

    @Test fun stayInTouchWaits() = runComposeUiTest {
        dialog { StayInTouchDialog("Sam", StayInTouchView(3, null, LocalDate(2026, 12, 19), false), null, {}, {}, saving = true) }
        onNodeWithTag("touch-off").assertIsNotEnabled()
        onNodeWithTag("touch-save").assertIsNotEnabled()
    }

    @Test fun aRenameWaits() = runComposeUiTest {
        dialog { PersonEditDialog("Edit person", "Sam", "sam", null, {}, { _, _ -> }, {}, saving = true) }
        onNodeWithTag("person-name").assertTakesNoText()
        onNodeWithTag("person-handle").assertTakesNoText()
        onNodeWithText("Save").assertIsNotEnabled()
        onNodeWithText("Cancel").assertIsEnabled()
    }

    private fun ComposeUiTest.openRename() {
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("Edit").performClick()
    }

    /** The rename waits for its save too, so a name typed meanwhile is never dropped when it closes (#141). */
    @Test fun theRenameWaitsForItsSave() = runComposeUiTest {
        val parked = mutableListOf<(Boolean) -> Unit>()
        val actions = object : PersonActions by RecordingActions() {
            override fun save(name: String, handle: String, onDone: (Boolean) -> Unit) {
                parked += onDone
            }
        }
        showPerson(state(), actions)
        openRename()
        onNodeWithTag("person-name").performTextReplacement("Samuel")
        onNodeWithText("Save").performClick()
        onNodeWithText("Save").assertIsNotEnabled()
        onNodeWithTag("person-name").assertTakesNoText()
        runOnIdle { parked.single()(true) }
        onNodeWithText("Edit person").assertDoesNotExist()
    }

    /** A rename that fails (a taken handle, say) unlocks the dialog to try again. */
    @Test fun aFailedRenameUnlocksTheDialog() = runComposeUiTest {
        val actions = object : PersonActions by RecordingActions() {
            override fun save(name: String, handle: String, onDone: (Boolean) -> Unit) {
                onDone(false)
            }
        }
        showPerson(state(), actions)
        openRename()
        onNodeWithText("Save").performClick()
        onNodeWithText("Edit person").assertExists()
        onNodeWithText("Save").assertIsEnabled()
        onNodeWithTag("person-name").performTextReplacement("Still editable")
    }

    /** The page knows which dialog's save is running: its Save waits until the write answers. */
    @Test fun theOpenDialogWaitsForItsSave() = runComposeUiTest {
        val parked = mutableListOf<(Boolean) -> Unit>()
        val actions = object : PersonActions by RecordingActions() {
            override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
                parked += onDone
            }
        }
        showPerson(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))), actions)
        onNodeWithTag("detail-5").performClick()
        onNodeWithTag("detail-text").performTextReplacement("New job at the bakery")
        onNodeWithText("Save").performClick()
        onNodeWithText("Save").assertIsNotEnabled()
        onNodeWithTag("detail-text").assertTakesNoText()
        runOnIdle { parked.single()(true) }
        onNodeWithTag("detail-text").assertDoesNotExist()
    }

    /** A save that fails unlocks the dialog to try again, even when it fails the same way twice. */
    @Test fun aFailedSaveUnlocksTheDialog() = runComposeUiTest {
        val message = mutableStateOf<UiText?>(null)
        val failure = UiText.Raw("Couldn't save")
        val actions = object : PersonActions by RecordingActions() {
            override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
                message.value = failure
                onDone(false)
            }
        }
        showPerson(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))), actions, message = message)
        onNodeWithTag("detail-5").performClick()
        onNodeWithText("Save").performClick()
        onNodeWithText("Couldn't save").assertExists()
        onNodeWithText("Save").assertIsEnabled()
        onNodeWithText("Save").performClick()
        onNodeWithText("Couldn't save").assertExists()
        onNodeWithText("Save").assertIsEnabled()
        onNodeWithTag("detail-text").performTextReplacement("Still editable")
    }

    /** A retry after a failure waits too: the old message is cleared, so it can't unlock the retry. */
    @Test fun aRetryAfterAFailureWaits() = runComposeUiTest {
        val message = mutableStateOf<UiText?>(null)
        val parked = mutableListOf<(Boolean) -> Unit>()
        var tries = 0
        val actions = object : PersonActions by RecordingActions() {
            override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
                if (++tries == 1) {
                    message.value = UiText.Raw("Couldn't save")
                    onDone(false)
                } else {
                    parked += onDone
                }
            }
        }
        showPerson(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))), actions, message = message)
        onNodeWithTag("detail-5").performClick()
        onNodeWithText("Save").performClick()
        onNodeWithText("Save").assertIsEnabled()
        onNodeWithText("Save").performClick()
        onNodeWithText("Save").assertIsNotEnabled()
        onNodeWithTag("detail-delete").assertIsNotEnabled()
    }

    /** Two taps on Save inside one frame start one save. */
    @Test fun aDoubleTapStartsOneSave() = runComposeUiTest {
        var calls = 0
        val actions = object : PersonActions by RecordingActions() {
            override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
                calls++
            }
        }
        showPerson(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))), actions)
        onNodeWithTag("detail-5").performClick()
        waitForIdle()
        mainClock.autoAdvance = false
        onNodeWithText("Save").performClick()
        onNodeWithText("Save").performClick()
        assertEquals(1, calls)
    }

    /** Leaving a dialog mid-save and opening it again gives an editable dialog. */
    @Test fun aDialogReopenedMidSaveIsEditable() = runComposeUiTest {
        val parked = mutableListOf<(Boolean) -> Unit>()
        val actions = object : PersonActions by RecordingActions() {
            override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
                parked += onDone
            }
        }
        showPerson(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))), actions)
        onNodeWithTag("detail-5").performClick()
        onNodeWithText("Save").performClick()
        onNodeWithText("Cancel").performClick()
        onNodeWithTag("detail-5").performClick()
        onNodeWithText("Save").assertIsEnabled()
        onNodeWithTag("detail-text").performTextReplacement("Still editable")
    }

    /** A closed dialog's save failing never unlocks the dialog open now: its own save still runs. */
    @Test fun anOldSavesFailureKeepsTheNewOneWaiting() = runComposeUiTest {
        val message = mutableStateOf<UiText?>(null)
        val parked = mutableListOf<(Boolean) -> Unit>()
        val actions = object : PersonActions by RecordingActions() {
            override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
                parked += onDone
            }
        }
        showPerson(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))), actions, message = message)
        onNodeWithTag("detail-5").performClick()
        onNodeWithText("Save").performClick()
        onNodeWithText("Cancel").performClick()
        onNodeWithTag("detail-5").performClick()
        onNodeWithText("Save").performClick()
        // The first save fails after the second started.
        runOnIdle {
            message.value = UiText.Raw("Couldn't save")
            parked[0](false)
        }
        onNodeWithText("Save").assertIsNotEnabled()
        onNodeWithTag("detail-text").assertTakesNoText()
    }
}

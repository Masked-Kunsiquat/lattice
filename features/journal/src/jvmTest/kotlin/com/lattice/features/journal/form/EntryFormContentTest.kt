package com.lattice.features.journal.form

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.journal.saving.escapedLength
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

/** The form's page: its two orders, its text field, and what it asks before closing or deleting (#180). */
@OptIn(ExperimentalTestApi::class)
class EntryFormContentTest {
    private val now = LocalDateTime(2026, 12, 21, 17, 30)
    private val today = LocalDate(2026, 12, 21)
    private var state by mutableStateOf(EntryFormUiState())
    private var closed = 0
    private var asked: List<Long>? = null

    /** What reached the view model, in order. */
    private val calls = mutableListOf<String>()

    /** System Back the form didn't take: the screen under it would handle it. */
    private var unhandledBacks = 0
    private val back = DirectNavigationEventInput()
    private val dispatcher = NavigationEventDispatcher(onBackCompletedFallback = { unhandledBacks++ }).apply { addInput(back) }
    private val backOwner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = dispatcher
    }

    /** Like the view model: a change is taken only while the form is editable. */
    private val actions = object : EntryFormActions {
        private fun edit(call: String, change: (EntryFormUiState) -> EntryFormUiState) {
            calls += call
            if (state.editable) state = change(state)
        }

        override fun setText(text: String) = edit("text $text") { it.copy(text = text) }
        override fun selectFace(face: Face) =
            edit("face") { it.copy(face = face.takeIf { f -> f != it.face }, hasContent = it.face != face, canSave = it.face != face) }
        override fun selectEnergy(step: EnergyStep?) = edit("energy") { it.copy(energy = step) }
        override fun tapTracker(id: Long) = edit("tap $id") { s -> s.copy(board = s.board.map { if (it.id == id) it.copy(active = !it.active) else it }) }
        override fun resetTracker(id: Long) = edit("reset $id") { it }
        override fun setTrackerValue(id: Long, value: Double?) = edit("value $id $value") { it }
        override fun toggleWith(personId: Long) = edit("with $personId") { it }
        override fun setMode(personId: Long, mode: ContactMode?) =
            edit("mode") { s -> s.copy(people = s.people.map { if (it.id == personId) it.copy(mode = mode) else it }) }
        override fun setOccurredAt(at: Instant) = edit("time") { it.copy(occurredAt = at) }
        override fun removePhoto(fileName: String) = edit("photo") { it }
        override fun writeInstead() = edit("write") { it.copy(writing = true) }
        override fun save() = edit("save ${state.text}") { it }
        override fun delete() = edit("delete") { it }
        override fun addPerson(handle: String, displayName: String) = edit("add") { it }
        override fun skipPerson(handle: String) = edit("skip") { it }
        override fun dismissPending() = edit("dismiss") { it }
    }

    private fun ComposeUiTest.show(initial: EntryFormUiState, fontScale: Float? = null, registry: SaveableStateRegistry? = null) {
        state = initial
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides backOwner,
                LocalDensity provides if (fontScale == null) density else Density(density.density, fontScale),
                LocalSaveableStateRegistry provides (registry ?: LocalSaveableStateRegistry.current),
            ) {
                LatticeTheme {
                    Box(if (fontScale == null) Modifier else Modifier.width(360.dp)) {
                        EntryFormContent(
                            state = state,
                            actions = actions,
                            now = now,
                            today = today,
                            onAddPhotos = null,
                            onPickPeople = { asked = it },
                            onClose = { closed++ },
                        )
                    }
                }
            }
        }
    }

    private fun trackers(n: Int, tapped: Long? = null) = (1L..n).map { id ->
        BoardTracker(id, "•", "Tracker $id", TrackerKind.TOGGLE, null, active = id == tapped, count = 0, value = null)
    }

    private val dana = PersonChip(4, "Dana Lee", selected = true, mode = null)
    private val ari = PersonChip(5, "Ari", selected = false, mode = null)
    private val everything = EntryFormUiState(face = Face.GOOD, hasContent = true, canSave = true, board = trackers(2), people = listOf(ari))
    private val written = EntryFormUiState(writing = true, text = "A walk", hasContent = true, canSave = true, board = trackers(2), people = listOf(ari))

    /** The page is a lazy list: a card below the fold isn't there until it is scrolled to. */
    private fun ComposeUiTest.scrollTo(text: String) = onNodeWithTag("form-page").performScrollToNode(hasText(text))

    private fun ComposeUiTest.fieldNode(): SemanticsNodeInteraction {
        onNodeWithTag("form-page").performScrollToNode(hasTestTag("entry-text"))
        return onNodeWithTag("entry-text")
    }

    private fun SemanticsNodeInteraction.assertFieldText(text: String) =
        assert(SemanticsMatcher("field text is $text") { it.config.getOrNull(SemanticsProperties.EditableText)?.text == text })

    // --- The first page ---

    @Test fun onlyTheQuestionShowsUntilAFaceIsPicked() = runComposeUiTest {
        show(EntryFormUiState(people = listOf(ari)))
        onNodeWithText("How are you?").assertExists()
        onNodeWithText("Who were you with?").assertDoesNotExist()
        onNodeWithTag("form-save").assertIsNotEnabled()
        onNodeWithContentDescription("How are you?: Good").performClick()
        waitForIdle()
        scrollTo("Who were you with?")
        onNodeWithTag("form-save").assertIsEnabled()
    }

    /** Clearing the face that opened the page must not take the page away, with whatever was typed on it. */
    @Test fun clearingTheFaceKeepsThePage() = runComposeUiTest {
        show(everything)
        onNodeWithContentDescription("How are you?: Good").performClick()
        waitForIdle()
        assertEquals(null, state.face)
        onNodeWithTag("form-page").assertExists()
        onNodeWithText("Write instead").assertDoesNotExist()
    }

    @Test fun writeInsteadOpensTheTextFirst() = runComposeUiTest {
        show(EntryFormUiState(board = trackers(2)))
        onNodeWithText("Write instead").performClick()
        waitForIdle()
        onNodeWithTag("entry-text").assertIsDisplayed()
        scrollTo("Trackers and people")
    }

    @Test fun anErrorShowsEvenOnTheFirstPage() = runComposeUiTest {
        show(EntryFormUiState(error = UiText.Raw("Couldn't check that save"), canSave = true, editable = false))
        onNodeWithText("How are you?").assertExists()
        onNodeWithTag("form-error").assertExists()
        onNodeWithTag("form-save").assertIsEnabled()
    }

    @Test fun anEditBeingReadShowsNeitherPage() = runComposeUiTest {
        show(EntryFormUiState(editing = true, loading = true, editable = false))
        onNodeWithText("How are you?").assertDoesNotExist()
        onNodeWithTag("form-page").assertDoesNotExist()
        onNodeWithTag("entry-date").assertIsNotEnabled()
    }

    // --- The two orders ---

    @Test fun fromAFaceEverythingShowsWithTheTextLast() = runComposeUiTest {
        show(everything)
        onNodeWithText("Trackers and people").assertDoesNotExist()
        for (title in listOf("What did today hold?", "Who were you with?", "Anything else?")) scrollTo(title)
        fieldNode().assertExists()
    }

    @Test fun writingPutsTheTextFirstAndTheRestBehindOneButton() = runComposeUiTest {
        show(written)
        val text = onNodeWithTag("entry-text").getBoundsInRoot()
        assertTrue(text.top < onNodeWithText("Mood (optional)").getBoundsInRoot().top)
        onNodeWithText("Who were you with?").assertDoesNotExist()
        scrollTo("Trackers and people")
        onNodeWithText("Trackers and people").performClick()
        waitForIdle()
        scrollTo("What did today hold?")
        scrollTo("Who were you with?")
        onNodeWithText("Trackers and people").assertDoesNotExist()
    }

    /** Nothing already tapped or marked hides behind the button, and undoing it doesn't close the cards. */
    @Test fun trackersAndPeopleAreOpenWhenThereAreSome() = runComposeUiTest {
        show(written.copy(board = trackers(2, tapped = 2)))
        waitForIdle()
        scrollTo("What did today hold?")
        onNodeWithTag("form-page").performScrollToNode(hasTestTag("tracker-2"))
        onNodeWithTag("tracker-2").performClick()
        waitForIdle()
        assertTrue(state.board.none { it.tapped })
        onNodeWithTag("tracker-2").assertExists()
    }

    // --- Mood ---

    @Test fun energyShowsOnlyUnderAFaceAndASecondTapClearsIt() = runComposeUiTest {
        show(written)
        onNodeWithTag("energy").assertDoesNotExist()
        onNodeWithContentDescription("How are you?: Bad").performScrollTo().performClick()
        waitForIdle()
        onNodeWithTag("energy").assertExists()
        onNodeWithText("High").performScrollTo().performClick()
        assertEquals(EnergyStep.HIGH, state.energy)
        onNodeWithText("High").performClick()
        assertEquals(null, state.energy)
    }

    // --- Trackers and people ---

    @Test fun moreTrackersExpandInPlace() = runComposeUiTest {
        show(everything.copy(board = trackers(8)))
        onNodeWithTag("form-page").performScrollToNode(hasTestTag("tracker-more"))
        onNodeWithTag("tracker-8").assertDoesNotExist()
        onNodeWithText("1 more tracker").assertExists()
        onNodeWithTag("tracker-more").performClick()
        onNodeWithTag("tracker-8").assertExists()
        onNodeWithTag("tracker-more").assertDoesNotExist()
    }

    @Test fun aHiddenTrackerHoldingATapShowsEveryTracker() = runComposeUiTest {
        show(everything.copy(board = trackers(8, tapped = 8)))
        onNodeWithTag("form-page").performScrollToNode(hasTestTag("tracker-8"))
        onNodeWithTag("tracker-more").assertDoesNotExist()
    }

    @Test fun someoneElseOpensThePickerWithThoseMarked() = runComposeUiTest {
        show(everything.copy(people = listOf(dana, ari)))
        onNodeWithTag("form-page").performScrollToNode(hasTestTag("people-open-picker"))
        onNodeWithTag("people-open-picker").performClick()
        assertEquals(listOf(4L), asked)
        state = state.copy(editable = false)
        waitForIdle()
        onNodeWithTag("people-open-picker").assertIsNotEnabled()
    }

    /** #199: only marked people get a row; each mode is named with its person, and a second tap clears it. */
    @Test fun aMarkedPersonsContactModeIsChosenAndCleared() = runComposeUiTest {
        show(everything.copy(people = listOf(dana, ari)))
        onNodeWithTag("form-page").performScrollToNode(hasTestTag("with-4"))
        onNodeWithTag("with-5").assertDoesNotExist()
        onNodeWithText("Call").assertDoesNotExist()
        onNodeWithContentDescription("Dana Lee: Call").assertIsOff().performClick()
        onNodeWithContentDescription("Dana Lee: Call").assertIsOn()
        onNodeWithText("Call").assertExists()
        onNodeWithContentDescription("Dana Lee: Call").performClick()
        assertEquals(null, state.people.first().mode)
    }

    // --- The text field ---

    @Test fun textReadAfterTheFirstFrameIsShownAndNotOverwritten() = runComposeUiTest {
        show(EntryFormUiState(editing = true, loading = true, editable = false))
        waitForIdle()
        state = written.copy(editing = true, text = "Lunch with @sam", textGeneration = 1)
        waitForIdle()
        fieldNode().assertFieldText("Lunch with @sam")
        assertFalse("text " in calls, "the field never reports its empty first frame back over the text")
    }

    @Test fun typingReachesTheViewModelAndSaveTakesTheLastOfIt() = runComposeUiTest {
        show(written.copy(text = ""))
        fieldNode().performTextInput("Walked ~park")
        waitForIdle()
        assertEquals("Walked ~park", state.text)
        // As if the last keystrokes were still on their way: Save hands over what the field holds.
        state = state.copy(text = "Walked")
        onNodeWithTag("form-save").performClick()
        waitForIdle()
        assertTrue("save Walked ~park" in calls, calls.toString())
    }

    private val sam = PersonSummary(7, "Sam Lee", "sam", null)

    /** In either order: the check-in's text knows names too, since #180. */
    @Test fun aNameSuggestionReplacesTheWholeWord() = runComposeUiTest {
        show(everything.copy(everyone = listOf(sam)))
        fieldNode().performTextReplacement("Lunch @sa")
        waitForIdle()
        scrollTo("Sam Lee  @sam")
        onNodeWithText("Sam Lee  @sam").performClick()
        waitForIdle()
        onNodeWithTag("entry-text").assertFieldText("Lunch @sam ")
        // A handle written in full is not suggested again.
        onNodeWithTag("entry-text").performTextReplacement("Lunch @sam")
        waitForIdle()
        onNodeWithText("Sam Lee  @sam").assertDoesNotExist()
    }

    @Test fun aNameSuggestionMidWordKeepsTheRest() = runComposeUiTest {
        show(written.copy(text = "@sa and more", everyone = listOf(sam)))
        fieldNode().performTextInputSelection(TextRange(2))
        waitForIdle()
        onNodeWithText("Sam Lee  @sam").performClick()
        waitForIdle()
        onNodeWithTag("entry-text").assertFieldText("@sam and more")
        onNodeWithTag("entry-text").assert(
            SemanticsMatcher("cursor at 4") { it.config.getOrNull(SemanticsProperties.TextSelectionRange) == TextRange(4) },
        )
    }

    @Test fun aPasteIsCutToWhatTheDraftCanHold() = runComposeUiTest {
        show(written.copy(text = "tail", textBudget = 1_000))
        fieldNode().performTextInputSelection(TextRange(0))
        onNodeWithTag("entry-text").performTextInput("a\n\"".repeat(400))
        waitForIdle()
        assertTrue(state.text.startsWith("a\n\"") && state.text.endsWith("tail"))
        assertTrue(escapedLength(state.text) in 995..1_000, "${escapedLength(state.text)}")
    }

    @Test fun aNameThatDoesNotFitIsNotInserted() = runComposeUiTest {
        val text = "a".repeat(95) + " @sa"
        show(written.copy(text = text, everyone = listOf(sam), textBudget = 100))
        waitForIdle()
        scrollTo("Sam Lee  @sam")
        onNodeWithText("Sam Lee  @sam").performClick()
        waitForIdle()
        fieldNode().assertFieldText(text)
    }

    /** An entry already over the budget (written before there was one) can't grow, and never loses its end. */
    @Test fun anOverlongEntryOnlyShrinks() = runComposeUiTest {
        val original = "x".repeat(200)
        show(written.copy(text = original, textBudget = 100))
        fieldNode().performTextInput("y")
        waitForIdle()
        onNodeWithTag("entry-text").assertFieldText(original)
        onNodeWithTag("entry-text").performTextReplacement(original.dropLast(1))
        waitForIdle()
        onNodeWithTag("entry-text").assertFieldText(original.dropLast(1))
    }

    /** The view model keeps the text, capped; a second copy in the Bundle could crash the app when Android saves it. */
    @Test fun theFieldKeepsNoCopyOfItsTextInTheBundle() = runComposeUiTest {
        val registry = SaveableStateRegistry(null) { true }
        show(written.copy(text = "large draft"), registry = registry)
        waitForIdle()
        val kept = registry.performSave().values.joinToString()
        assertFalse(kept.contains("large draft"), kept)
    }

    @Test fun showsAsAppearsOnlyWithTokens() = runComposeUiTest {
        show(written.copy(text = "Coffee with @sam", names = mapOf("sam" to "Sam Lee")))
        onNodeWithTag("shows-as").assertTextContains("Coffee with Sam Lee", substring = true)
        state = state.copy(text = "Plain")
        waitForIdle()
        onNodeWithTag("shows-as").assertDoesNotExist()
    }

    /** What is changed while a save runs would be dropped: the text and the chips wait, and an open picker closes (#140 review). */
    @Test fun aSaveLocksTheTextAndTheTime() = runComposeUiTest {
        show(written)
        onNodeWithTag("entry-date").performClick()
        waitForIdle()
        onNodeWithTag("entry-date-picker").assertExists()
        state = state.copy(editable = false)
        waitForIdle()
        onNodeWithTag("entry-date-picker").assertDoesNotExist()
        onNodeWithTag("entry-date").assertIsNotEnabled()
        onNodeWithTag("entry-time").assertIsNotEnabled()
        onNodeWithTag("entry-text").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
    }

    @Test fun saveStaysOnScreenWithTheErrorAboveIt() = runComposeUiTest {
        show(written.copy(text = (1..200).joinToString("\n") { "line $it" }, error = UiText.Raw("Couldn't save")))
        onNodeWithTag("form-save").assertIsDisplayed()
        assertTrue(onNodeWithTag("form-error").getBoundsInRoot().bottom <= onNodeWithTag("form-save").getBoundsInRoot().top)
    }

    // --- The header, closing and deleting ---

    @Test fun theChipsShowNowOrTheChosenTime() = runComposeUiTest {
        show(everything)
        onNodeWithTag("entry-date").assertTextContains("Mon, Dec 21")
        onNodeWithTag("entry-time").assertTextContains("5:30 PM")
        state = everything.copy(occurredAt = Instant.parse("2026-12-20T21:05:00Z"))
        waitForIdle()
        onNodeWithTag("entry-date").assertTextContains("Sun, Dec 20")
        onNodeWithTag("entry-time").assertTextContains("9:05 PM")
    }

    @Test fun closingWithNothingToLoseLeavesAtOnce() = runComposeUiTest {
        show(everything)
        onNodeWithTag("form-close").performClick()
        assertEquals(1, closed)
        onNodeWithText("Discard changes?").assertDoesNotExist()
    }

    @Test fun closeAndBackAskBeforeLosingSomething() = runComposeUiTest {
        show(everything.copy(changed = true))
        runOnIdle { back.backCompleted() }
        waitForIdle()
        assertEquals(0, unhandledBacks)
        onNodeWithText("Discard changes?").assertExists()
        onNodeWithTag("confirm-cancel").performClick()
        onNodeWithTag("form-close").performClick()
        assertEquals(0, closed)
        onNodeWithTag("confirm-delete").performClick()
        assertEquals(1, closed)
    }

    @Test fun aSavedFormLeavesWithoutAskingAndClosesAnOpenPrompt() = runComposeUiTest {
        show(everything.copy(changed = true))
        onNodeWithTag("form-close").performClick()
        onNodeWithText("Discard changes?").assertExists()
        state = state.copy(saved = true, editable = false)
        waitForIdle()
        onNodeWithText("Discard changes?").assertDoesNotExist()
        assertEquals(0, closed)
        runOnIdle { back.backCompleted() }
        waitForIdle()
        assertEquals(1, unhandledBacks)
    }

    @Test fun onlyAnEditCanBeDeletedAndItAsksFirst() = runComposeUiTest {
        show(everything)
        onNodeWithTag("form-more").assertDoesNotExist()
        state = everything.copy(editing = true)
        waitForIdle()
        onNodeWithTag("form-more").performClick()
        onNodeWithTag("form-delete").performClick()
        onNodeWithText("Delete this entry?").assertExists()
        onNodeWithTag("confirm-cancel").performClick()
        assertFalse("delete" in calls)
        onNodeWithTag("form-more").performClick()
        onNodeWithTag("form-delete").performClick()
        onNodeWithTag("confirm-delete").performClick()
        assertTrue("delete" in calls)
    }

    @Test fun deleteStaysReachableWithLargeTextAndAnOlderDate() = runComposeUiTest {
        show(everything.copy(editing = true, occurredAt = Instant.parse("2025-12-04T09:05:00Z")), fontScale = 2f)
        val root = onRoot().getBoundsInRoot()
        val more = onNodeWithTag("form-more").getBoundsInRoot()
        assertTrue(more.right <= root.right && more.right - more.left >= 40.dp, "More is clipped: $more in $root")
        onNodeWithTag("form-more").performClick()
        onNodeWithTag("form-delete").assertExists()
    }
}

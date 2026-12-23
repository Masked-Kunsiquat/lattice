package com.lattice.features.journal.entry

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.ui.text.UiText
import kotlinx.datetime.LocalDate
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/** The editor's frame: its back guard, its Close, and check-in mode (#165). */
@OptIn(ExperimentalTestApi::class)
class EntryEditorContentTest {
    private var closed = 0
    private var deleted = 0
    /** System Back the editor didn't take: the screen under it would handle it. */
    private var unhandledBacks = 0
    private val back = DirectNavigationEventInput()
    private val dispatcher = NavigationEventDispatcher(onBackCompletedFallback = { unhandledBacks++ }).apply { addInput(back) }
    private val backOwner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = dispatcher
    }

    private val at = Instant.parse("2026-12-04T09:05:00Z")
    private val clean = EntryEditorUiState(
        loaded = true,
        isNew = false,
        text = "A walk",
        occurredAt = at,
        baseline = EditorBaseline("A walk", null, at),
    )

    private val today = LocalDate(2026, 12, 22)
    private val sam = PersonSummary(7, "Sam Lee", "sam", null)
    private val long = clean.copy(today = today)

    private fun SemanticsNodeInteraction.assertFieldText(text: String) =
        assert(SemanticsMatcher("field text is $text") { it.config.getOrNull(SemanticsProperties.EditableText)?.text == text })

    private fun androidx.compose.ui.test.ComposeUiTest.show(
        initial: EntryEditorUiState,
        fontScale: Float? = null,
    ): (EntryEditorUiState) -> Unit {
        var state by mutableStateOf(initial)
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides backOwner,
                LocalDensity provides if (fontScale == null) density else Density(density.density, fontScale),
            ) { LatticeTheme { Box(if (fontScale == null) Modifier else Modifier.width(360.dp)) {
                EntryEditorContent(
                    state = state,
                    onClose = { closed++ },
                    onText = { t -> state = state.copy(text = t) },
                    onMood = {},
                    onClearMood = {},
                    onOccurredAt = {},
                    onAddPhotos = null,
                    onRemovePhoto = {},
                    onSave = {},
                    onDelete = { deleted++ },
                    onAddPerson = { _, _ -> },
                    onSkipPerson = {},
                    onDismissPending = {},
                )
            } } }
        }
        return { state = it }
    }

    @Test fun closeWithoutChangesLeaves() = runComposeUiTest {
        show(clean)
        onNodeWithTag("editor-close").performClick()
        waitForIdle()
        assertEquals(1, closed)
        onNodeWithText("Discard changes?").assertDoesNotExist()
    }

    @Test fun closeWithChangesAsksFirst() = runComposeUiTest {
        show(clean.copy(text = "A longer walk"))
        onNodeWithTag("editor-close").performClick()
        waitForIdle()
        onNodeWithText("Discard changes?").assertExists()
        assertEquals(0, closed)
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(1, closed)
    }

    @Test fun systemBackWithChangesAsksFirst() = runComposeUiTest {
        show(clean.copy(text = "A longer walk"))
        runOnIdle { back.backCompleted() }
        waitForIdle()
        onNodeWithText("Discard changes?").assertExists()
        assertEquals(0, unhandledBacks)
    }

    @Test fun aSavedEditorLeavesWithoutAsking() = runComposeUiTest {
        show(clean.copy(text = "A longer walk", saved = true))
        runOnIdle { back.backCompleted() }
        waitForIdle()
        assertEquals(1, unhandledBacks)
        onNodeWithTag("editor-close").performClick()
        waitForIdle()
        assertEquals(1, closed)
        onNodeWithText("Discard changes?").assertDoesNotExist()
    }

    @Test fun anOpenDiscardPromptClosesWhenTheSaveLands() = runComposeUiTest {
        val dirty = clean.copy(text = "A longer walk", saving = true)
        val set = show(dirty)
        onNodeWithTag("editor-close").performClick()
        waitForIdle()
        onNodeWithText("Discard changes?").assertExists()
        set(dirty.copy(saving = false, saved = true))
        waitForIdle()
        onNodeWithText("Discard changes?").assertDoesNotExist()
        assertEquals(0, closed)
    }

    @Test fun moreStaysReachableWithLargeTextAndAnOlderDate() = runComposeUiTest {
        show(long.copy(occurredAt = Instant.parse("2025-12-04T09:05:00Z")), fontScale = 2f)
        val root = onRoot().getBoundsInRoot()
        val more = onNodeWithTag("editor-more").getBoundsInRoot()
        kotlin.test.assertTrue(more.right <= root.right && more.right - more.left >= 40.dp, "More is clipped: $more in $root")
        onNodeWithTag("editor-more").performClick()
        onNodeWithTag("editor-delete").assertExists()
    }

    @Test fun checkInModeIsUnchanged() = runComposeUiTest {
        show(clean.copy(isCheckIn = true))
        onNodeWithText("Edit check-in").assertExists()
        onNodeWithText("Note").assertExists()
        onNodeWithTag("editor-close").assertDoesNotExist()
    }

    @Test fun headerShowsDateTimeAndMenuOnlyWhenEditing() = runComposeUiTest {
        val set = show(long.copy(isNew = true))
        onNodeWithTag("entry-date").assertTextContains("Fri 4 Dec")
        onNodeWithTag("entry-time").assertTextContains("09:05")
        onNodeWithTag("editor-more").assertDoesNotExist()

        set(long.copy(isNew = false))
        waitForIdle()
        onNodeWithTag("editor-more").performClick()
        onNodeWithTag("editor-delete").performClick()
        waitForIdle()
        onNodeWithText("Delete this entry?").assertExists()
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(1, deleted)
    }

    @Test fun atSuggestionReplacesTheWholeWord() = runComposeUiTest {
        show(long.copy(people = listOf(sam)))
        onNodeWithTag("entry-text").performTextReplacement("Lunch @sa")
        waitForIdle()
        onNodeWithText("Sam Lee  @sam").performClick()
        waitForIdle()
        onNodeWithTag("entry-text").assertFieldText("Lunch @sam ")
    }

    @Test fun atSuggestionMidWordReplacesTheWholeWordAndKeepsTheRest() = runComposeUiTest {
        show(long.copy(text = "@sam and more", people = listOf(sam), baseline = null))
        onNodeWithTag("entry-text").performTextInputSelection(TextRange(3))
        waitForIdle()
        onNodeWithText("Sam Lee  @sam").performClick()
        waitForIdle()
        onNodeWithTag("entry-text").assertFieldText("@sam and more")
        onNodeWithTag("entry-text").assert(
            SemanticsMatcher("cursor at 4") { it.config.getOrNull(SemanticsProperties.TextSelectionRange) == TextRange(4) },
        )
    }

    @Test fun anAtPickOverTheCapInsertsNothing() = runComposeUiTest {
        var filler = DRAFT_TEXT_CAP - 200
        while (editorDraftEncodedLength("a".repeat(filler) + " @sa", null, at) < DRAFT_TEXT_CAP - 1) filler++
        val text = "a".repeat(filler) + " @sa"
        show(long.copy(text = text, people = listOf(sam), baseline = null))
        waitForIdle()
        onNodeWithText("Sam Lee  @sam").performClick()
        waitForIdle()
        onNodeWithTag("entry-text").assertFieldText(text)
    }

    @Test fun showsAsAppearsOnlyWithTokens() = runComposeUiTest {
        val set = show(long.copy(text = "Coffee with @sam", names = mapOf("sam" to "Sam Lee")))
        onNodeWithTag("editor-shows-as").assertTextContains("Coffee with Sam Lee", substring = true)
        set(long.copy(text = "Plain", names = mapOf("sam" to "Sam Lee")))
        waitForIdle()
        onNodeWithTag("editor-shows-as").assertDoesNotExist()
    }

    @Test fun saveStaysOnScreenWithALongText() = runComposeUiTest {
        show(long.copy(text = (1..200).joinToString("\n") { "line $it" }, baseline = null))
        waitForIdle()
        onNodeWithTag("editor-save").assertIsDisplayed()
    }

    @Test fun errorShowsAboveSave() = runComposeUiTest {
        show(long.copy(error = UiText.Raw("Couldn't save")))
        onNodeWithTag("editor-error").assertExists()
        onNodeWithText("Couldn't save").assertExists()
        kotlin.test.assertTrue(
            onNodeWithTag("editor-error").getBoundsInRoot().bottom <= onNodeWithTag("editor-save").getBoundsInRoot().top,
            "the error line sits above Save",
        )
    }
}

package com.lattice.features.journal.entry

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import com.lattice.core.data.tokens.TokenKind
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

/** The editor's text field: what the view model holds and what the field shows stay the same. */
@OptIn(ExperimentalTestApi::class)
class EntryEditorFieldTest {
    private val texts = mutableListOf<String>()

    private fun androidx.compose.ui.test.ComposeUiTest.show(initial: EntryEditorUiState): (EntryEditorUiState) -> Unit {
        var state by mutableStateOf(initial)
        setContent {
            LatticeTheme {
                EntryEditorContent(
                    state = state,
                    onClose = {},
                    // Like the view model: an edit during a save is ignored.
                    onText = { t ->
                        texts += t
                        if (!state.saving) state = state.copy(text = t)
                    },
                    onMood = {},
                    onClearMood = {},
                    onOccurredAt = {},
                    onAddPhotos = null,
                    onRemovePhoto = {},
                    onSave = {},
                    onDelete = {},
                    onAddPerson = { _, _ -> },
                    onSkipPerson = {},
                    onDismissPending = {},
                )
            }
        }
        return { state = it }
    }

    private fun SemanticsNodeInteraction.assertFieldText(text: String) =
        assert(SemanticsMatcher("field text is $text") { it.config.getOrNull(SemanticsProperties.EditableText)?.text == text })

    private val loading = EntryEditorUiState(occurredAt = Instant.parse("2026-12-03T09:30:00Z"))

    @Test fun textLoadedAfterTheFirstFrameIsShownAndNotOverwritten() = runComposeUiTest {
        val set = show(loading)
        waitForIdle()
        set(loading.copy(loaded = true, isNew = false, text = "Lunch with @sam"))
        waitForIdle()
        onNodeWithTag("entry-text").assertFieldText("Lunch with @sam")
        // The field never reports its empty first frame back over the loaded text.
        assertEquals(emptyList(), texts.filter { it.isEmpty() })
    }

    @Test fun typingReachesTheViewModel() = runComposeUiTest {
        show(loading.copy(loaded = true, isNew = true))
        onNodeWithTag("entry-text").performTextInput("Walked ~park")
        waitForIdle()
        assertEquals("Walked ~park", texts.last())
    }

    @Test fun aLargePasteIsCutToTheEncodedDraftBudget() = runComposeUiTest {
        val initial = loading.copy(loaded = true, isNew = true, text = "tail")
        show(initial)
        val paste = "a\n\"".repeat((DRAFT_TEXT_CAP + 10) / 3)
        onNodeWithTag("entry-text").performTextInputSelection(TextRange(0))
        onNodeWithTag("entry-text").performTextInput(paste)
        waitForIdle()

        val kept = texts.last()
        assertTrue(kept.length < paste.length + initial.text.length)
        assertTrue(EditorDraft.of(kept, initial.mood, initial.occurredAt).encode().length <= DRAFT_TEXT_CAP)
        assertTrue(kept.startsWith("a\n\""))
        assertTrue(kept.endsWith("tail"))
    }

    @Test fun editingAnOverBudgetEntryDoesNotTruncateItsExistingSuffix() = runComposeUiTest {
        val original = "x".repeat(DRAFT_TEXT_CAP + 1)
        val initial = loading.copy(loaded = true, isNew = false, text = original)
        show(initial)
        onNodeWithTag("entry-text").performTextInput("y")
        waitForIdle()

        onNodeWithTag("entry-text").assertFieldText(original)
    }

    @Test fun deletingFromAnOverBudgetEntryDoesNotApplyAnotherCap() = runComposeUiTest {
        val original = "x".repeat(DRAFT_TEXT_CAP + 1)
        val initial = loading.copy(loaded = true, isNew = false, text = original)
        show(initial)
        val afterDelete = original.dropLast(1)
        onNodeWithTag("entry-text").performTextReplacement(afterDelete)
        waitForIdle()

        onNodeWithTag("entry-text").assertFieldText(afterDelete)
    }

    @Test fun theTextFieldDoesNotSaveAnotherCopyOfItsText() = runComposeUiTest {
        val registry = SaveableStateRegistry(null) { true }
        val state = loading.copy(loaded = true, isNew = true, text = "large draft")
        setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                LatticeTheme {
                    EntryEditorContent(
                        state = state,
                        onClose = {}, onText = {}, onMood = {}, onClearMood = {}, onOccurredAt = {},
                        onAddPhotos = null, onRemovePhoto = {}, onSave = {}, onDelete = {}, onAddPerson = { _, _ -> },
                        onSkipPerson = {}, onDismissPending = {},
                    )
                }
            }
        }
        waitForIdle()

        val saved = registry.performSave().orEmpty().values.joinToString()
        assertFalse(saved.contains("large draft"), saved)
    }

    @Test fun theFieldIsReadOnlyWhileSaving() = runComposeUiTest {
        show(loading.copy(loaded = true, isNew = true, text = "Draft", saving = true))
        // A read-only field takes no text input at all, so no edit can be dropped by the view model.
        onNodeWithTag("entry-text").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        onNodeWithTag("entry-text").assertFieldText("Draft")
        assertEquals(emptyList(), texts)
    }

    @Test fun tokenStylesCoverExactlyTheTokens() {
        val text = "Coffee #coffee(2) with @sam"
        val styles = tokenStyles(text) { if (it == TokenKind.PERSON) Color.Red else Color.Blue }
        assertEquals(listOf("#coffee(2)", "@sam"), styles.map { text.substring(it.start, it.end) })
        assertEquals(Color.Red, styles[1].item.color)
        // The read view's highlighted text carries the same styles over unchanged characters.
        val annotated = highlightTokens(text) { if (it == TokenKind.PERSON) Color.Red else Color.Blue }
        assertEquals(text, annotated.text)
        assertEquals(styles, annotated.spanStyles)
    }

    /** A date or time picked while the save runs would be dropped: they wait (#140 review). */
    @Test fun theDateAndTimeWaitWhileSaving() = runComposeUiTest {
        show(loading.copy(loaded = true, isNew = true, text = "Draft", saving = true))
        onNodeWithTag("entry-date").assertIsNotEnabled()
        onNodeWithTag("entry-time").assertIsNotEnabled()
    }

    /** A picker left open when the save starts closes, so nothing confirmed in it is lost (#140 review). */
    @Test fun aSaveClosesAnOpenPicker() = runComposeUiTest {
        val set = show(loading.copy(loaded = true, isNew = true, text = "Draft"))
        onNodeWithTag("entry-date").performClick()
        waitForIdle()
        onNodeWithTag("entry-date-picker").assertExists()
        set(loading.copy(loaded = true, isNew = true, text = "Draft", saving = true))
        waitForIdle()
        onNodeWithTag("entry-date-picker").assertDoesNotExist()
    }
}

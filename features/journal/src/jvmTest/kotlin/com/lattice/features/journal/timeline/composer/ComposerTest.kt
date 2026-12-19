package com.lattice.features.journal.timeline.composer

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import com.lattice.features.journal.entry.DRAFT_TEXT_CAP
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ComposerTest {
    private val mira = PersonSummary(1, "Mira Calder", "mira", lastWith = null)

    @Test fun sendIsDisabledForBlankText() = runComposeUiTest {
        var state by mutableStateOf(ComposerUiState(text = ""))
        setContent {
            LatticeTheme { Composer(state, TextFieldState(state.text), onFace = {}, onSend = {}, onOpen = {}) }
        }
        onNodeWithContentDescription("Save entry").assertIsNotEnabled()
        state = ComposerUiState(text = "  ")
        onNodeWithContentDescription("Save entry").assertIsNotEnabled()
        state = ComposerUiState(text = "x")
        onNodeWithContentDescription("Save entry").assertIsEnabled()
    }

    @Test fun theFacesAreColouredAndSelectable() = runComposeUiTest {
        val picked = mutableListOf<Face>()
        setContent {
            LatticeTheme {
                Composer(ComposerUiState(text = "tea", face = Face.GOOD), TextFieldState("tea"), onFace = { picked += it }, onSend = {}, onOpen = {})
            }
        }
        onNodeWithContentDescription("Good").assertIsSelected()
        onNodeWithContentDescription("Great").assertIsNotSelected()
        onNodeWithContentDescription("Great").performClick()
        assertEquals(listOf(Face.GREAT), picked)
    }

    @Test fun aMentionOffersPeopleAndInsertsTheHandle() = runComposeUiTest {
        val box = TextFieldState("tea @mi", TextRange(7))
        setContent {
            LatticeTheme {
                Composer(ComposerUiState(text = "tea @mi", people = listOf(mira)), box, onFace = {}, onSend = {}, onOpen = {})
            }
        }
        onNodeWithText("Mira Calder  @mira").performClick()
        runOnIdle {
            assertEquals("tea @mira ", box.text.toString())
            assertEquals(TextRange(10), box.selection)
        }
    }

    @Test fun theOpenButtonIsDisabledWhileSaving() = runComposeUiTest {
        setContent {
            LatticeTheme {
                Composer(ComposerUiState(text = "x", saving = true), TextFieldState("x"), onFace = {}, onSend = {}, onOpen = {})
            }
        }
        onNodeWithContentDescription("Open in the full editor").assertIsNotEnabled()
        onNodeWithContentDescription("Save entry").assertIsNotEnabled()
        onNodeWithContentDescription("Good").assertIsNotEnabled()
    }

    @Test fun theOpenButtonOpens() = runComposeUiTest {
        var opened = 0
        setContent {
            LatticeTheme { Composer(ComposerUiState(text = "x"), TextFieldState("x"), onFace = {}, onSend = {}, onOpen = { opened++ }) }
        }
        onNodeWithContentDescription("Open in the full editor").assertIsEnabled().performClick()
        assertEquals(1, opened)
    }

    @Test fun theBoxResetsOnANewGeneration() = runComposeUiTest {
        var state by mutableStateOf(ComposerUiState(text = "a", generation = 0))
        val typed = mutableListOf<String>()
        lateinit var box: TextFieldState
        setContent { box = rememberComposerText(state, onText = { typed += it }) }
        runOnIdle { assertEquals("a", box.text.toString()) }
        state = ComposerUiState(text = "", generation = 1)
        runOnIdle { assertEquals("", box.text.toString()) }
        typed.clear()
        runOnIdle { box.edit { append("b") } }
        runOnIdle { assertEquals("b", typed.last()) }
    }

    private val field = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)

    /** The field stays enabled (so it keeps focus and the keyboard) but read-only while locked. */
    @Test fun theFieldStaysEnabledButReadOnlyWhileLocked() = runComposeUiTest {
        setContent {
            LatticeTheme {
                Composer(ComposerUiState(text = "x", saving = true), TextFieldState("x"), onFace = {}, onSend = {}, onOpen = {})
            }
        }
        onNode(field).assertIsEnabled()
        onNode(field).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
    }

    @Test fun aFocusedFieldKeepsFocusAcrossASave() = runComposeUiTest {
        var state by mutableStateOf(ComposerUiState(text = "x"))
        val box = TextFieldState("x")
        setContent { LatticeTheme { Composer(state, box, onFace = {}, onSend = {}, onOpen = {}) } }
        onNode(field).requestFocus()
        onNode(field).assertIsFocused()
        state = ComposerUiState(text = "x", saving = true)
        waitForIdle()
        onNode(field).assertIsFocused()
        state = ComposerUiState(text = "", saving = false, generation = 1)
        waitForIdle()
        onNode(field).assertIsFocused()
    }

    /** A huge paste is cut at the draft cap, so the saved state can always carry the draft. */
    @Test fun aPasteIsCutAtTheDraftCap() = runComposeUiTest {
        val box = TextFieldState()
        setContent { LatticeTheme { Composer(ComposerUiState(), box, onFace = {}, onSend = {}, onOpen = {}) } }
        onNode(field).performTextInput("x".repeat(DRAFT_TEXT_CAP + 10))
        runOnIdle { assertEquals(DRAFT_TEXT_CAP, box.text.length) }
    }

    @Test fun aCutNeverEndsOnAHighSurrogate() {
        val text = "a".repeat(DRAFT_TEXT_CAP - 1) + "\uD83D\uDE00" + "tail"
        val cut = composerTextCut(text)
        assertEquals(DRAFT_TEXT_CAP - 1, cut)
        assertEquals(DRAFT_TEXT_CAP, composerTextCut("a".repeat(DRAFT_TEXT_CAP + 5)))
        assertEquals(3, composerTextCut("abc"))
    }

    /** The box's text is the view model's to keep (its draft), never the Bundle's: a huge text could crash saving state. */
    @Test fun theBoxIsNotSavedInTheBundle() = runComposeUiTest {
        val registry = androidx.compose.runtime.saveable.SaveableStateRegistry(null) { true }
        lateinit var box: TextFieldState
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides registry) {
                box = rememberComposerText(ComposerUiState(text = "a"), onText = {})
            }
        }
        runOnIdle { box.edit { append("typed") } }
        runOnIdle { assertEquals(emptyMap(), registry.performSave()) }
    }

    @Test fun theComposerShowsAtMostThreeSuggestions() = runComposeUiTest {
        val people = (1..5).map { PersonSummary(it.toLong(), "Mira $it", "mira$it", lastWith = null) }
        setContent {
            LatticeTheme {
                Composer(ComposerUiState(text = "hi @mira", people = people), TextFieldState("hi @mira", TextRange(8)), onFace = {}, onSend = {}, onOpen = {})
            }
        }
        assertEquals(3, onAllNodesWithText("Mira", substring = true).fetchSemanticsNodes().size)
    }
}

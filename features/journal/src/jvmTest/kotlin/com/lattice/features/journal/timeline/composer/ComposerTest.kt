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
import com.lattice.features.journal.entry.EditorDraft
import com.lattice.core.data.mood.Mood
import kotlin.time.Instant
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
import kotlin.test.assertTrue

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

    /** A pick inside a word with a space after it adds no second space (#173). */
    @Test fun aPickMidWordAddsNoSecondSpace() = runComposeUiTest {
        val box = TextFieldState("@mi and more", TextRange(2))
        setContent {
            LatticeTheme {
                Composer(ComposerUiState(text = "@mi and more", people = listOf(mira)), box, onFace = {}, onSend = {}, onOpen = {})
            }
        }
        onNodeWithText("Mira Calder  @mira").performClick()
        runOnIdle {
            assertEquals("@mira and more", box.text.toString())
            assertEquals(TextRange(5), box.selection)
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

    /** The longest the saved draft can be for [text], over every face. */
    /** What the composer measures: its own draft or the editor's after a hand-off, whichever is longer. */
    private fun encodedLength(text: String) = maxOf(
        Face.entries.maxOf { ComposerDraft.of(text, it).encode().length },
        Face.entries.maxOf { EditorDraft.of(text, Mood(it.valence, null), Instant.fromEpochMilliseconds(Long.MAX_VALUE)).encode().length },
    )

    /** A huge paste is cut so the ENCODED draft still fits the cap (the view model stops saving past it). */
    @Test fun aPasteIsCutSoTheEncodedDraftFits() = runComposeUiTest {
        val box = TextFieldState()
        setContent { LatticeTheme { Composer(ComposerUiState(), box, onFace = {}, onSend = {}, onOpen = {}) } }
        onNode(field).performTextInput("x".repeat(DRAFT_TEXT_CAP + 10))
        runOnIdle {
            val n = encodedLength(box.text.toString())
            assertTrue(n <= DRAFT_TEXT_CAP, "encoded $n")
            assertTrue(n >= DRAFT_TEXT_CAP - 3, "encoded $n is cut too short")
        }
    }

    @Test fun aPasteFullOfEscapesIsCutSoTheEncodedDraftFits() = runComposeUiTest {
        val box = TextFieldState()
        setContent { LatticeTheme { Composer(ComposerUiState(), box, onFace = {}, onSend = {}, onOpen = {}) } }
        onNode(field).performTextInput("a\n\"".repeat(DRAFT_TEXT_CAP / 2))
        runOnIdle {
            val n = encodedLength(box.text.toString())
            assertTrue(n <= DRAFT_TEXT_CAP, "encoded $n")
            assertTrue(n >= DRAFT_TEXT_CAP - 6, "encoded $n is cut too short")
        }
    }

    /**
     * ↗ hands the text to the editor, whose saved draft is a little longer (a time and an energy field).
     * What the composer keeps must fit there too, or a kill in the editor loses it (CodeRabbit on #148).
     */
    @Test fun whatTheComposerKeepsAlsoFitsTheEditorsDraft() {
        for (face in Face.entries) {
            for (text in listOf("a".repeat(DRAFT_TEXT_CAP), "a\n\"".repeat(DRAFT_TEXT_CAP / 2))) {
                val kept = text.take(composerTextCut(text))
                val editor = EditorDraft.of(kept, Mood(face.valence, null), Instant.fromEpochMilliseconds(Long.MAX_VALUE)).encode().length
                assertTrue(editor <= DRAFT_TEXT_CAP, "$face: the editor's draft is $editor")
            }
        }
    }

    @Test fun aCutNeverEndsOnAHighSurrogate() {
        val budget = DRAFT_TEXT_CAP - encodedLength("")
        val text = "a".repeat(budget - 1) + "\uD83D\uDE00" + "tail"
        assertEquals(budget - 1, composerTextCut(text))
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

    /** Picking a suggestion edits the box without the cut, so it must not push the draft past its budget. */
    @Test fun aSuggestionThatWouldOverflowTheBudgetIsNotInserted() = runComposeUiTest {
        val noor = PersonSummary(2, "Noor Haddad", "noor", lastWith = null)
        val budget = DRAFT_TEXT_CAP - encodedLength("")
        val text = "a".repeat(budget - 4) + " @no"
        val box = TextFieldState(text, TextRange(text.length))
        setContent {
            LatticeTheme { Composer(ComposerUiState(text = text, people = listOf(noor)), box, onFace = {}, onSend = {}, onOpen = {}) }
        }
        onNodeWithText("Noor Haddad  @noor").performClick()
        runOnIdle {
            assertEquals(text, box.text.toString())
            assertTrue(encodedLength(box.text.toString()) <= DRAFT_TEXT_CAP)
        }
    }
}

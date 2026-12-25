package com.lattice.features.settings.trackers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.settings.TrackerDraft
import com.lattice.features.settings.TrackerError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The tracker editor sheet (#169): invented trackers only. */
@OptIn(ExperimentalTestApi::class)
class TrackerSheetContentTest {
    private val coffee =
        TrackerEntity(id = 2, tag = "coffee", label = "Coffee", emoji = "☕", kind = TrackerKind.COUNT, unit = "cups", onBoard = true, boardOrder = 1)

    private class Calls {
        val list = mutableListOf<String>()
        var draft: TrackerDraft? = null
    }

    /** A stand-in for the platform's picker: one button that picks the walker. */
    private object FakePicker : EmojiPicker {
        @Composable
        override fun Show(onPick: (String) -> Unit, modifier: Modifier) {
            Button(onClick = { onPick("🚶") }, modifier = modifier) { Text("Walk") }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.sheet(
        initial: TrackerEntity?,
        error: TrackerError? = null,
        calls: Calls = Calls(),
        picker: EmojiPicker? = null,
    ): Calls {
        setContent {
            LatticeTheme {
                TrackerSheetContent(
                    initial = initial,
                    error = error,
                    onChange = { calls.list += "change" },
                    onSave = {
                        calls.draft = it
                        calls.list += "save"
                    },
                    onArchive = { calls.list += "archive" },
                    onRestore = { calls.list += "restore" },
                    onCancel = { calls.list += "cancel" },
                    emojiPicker = picker,
                )
            }
        }
        return calls
    }

    @Test fun theTagIsEditableOnlyWhenAdding() = runComposeUiTest {
        var adding by androidx.compose.runtime.mutableStateOf(true)
        setContent {
            LatticeTheme {
                TrackerSheetContent(initial = if (adding) null else coffee, error = null, onChange = {
                }, onSave = {}, onArchive = {}, onRestore = {}, onCancel = {})
            }
        }
        onNodeWithText("Add tracker").assertExists()
        onNodeWithTag("tracker-tag").assertIsEnabled()
        onNodeWithText("What you type in an entry: #tag. It can't change later.").assertExists()
        onNodeWithTag("tracker-tag").performTextInput("sauna")
        onNodeWithText("What you type in an entry: #sauna. It can't change later.").assertExists()
        adding = false
        waitForIdle()
        onNodeWithText("Edit tracker").assertExists()
        onNodeWithTag("tracker-tag").assertIsNotEnabled()
        onNodeWithText("Can't change: your entries use #coffee.").assertExists()
    }

    @Test fun eachKindExplainsItself() = runComposeUiTest {
        sheet(null)
        onNodeWithText("Did it or not, once a day.").assertExists()
        onNodeWithText("Count").performClick()
        onNodeWithText("How many times: each tap adds one.").assertExists()
        onNodeWithText("Did it or not, once a day.").assertDoesNotExist()
        onNodeWithText("Value").performClick()
        onNodeWithText("A number you type, like hours of sleep.").assertExists()
    }

    @Test fun theUnitHidesForToggleAndClears() = runComposeUiTest {
        val calls = sheet(null)
        onNodeWithTag("tracker-unit").assertDoesNotExist()
        onNodeWithText("Count").performClick()
        onNodeWithTag("tracker-unit").performTextInput("cups")
        onNodeWithText("Toggle").performClick()
        onNodeWithTag("tracker-unit").assertDoesNotExist()
        onNodeWithText("Count").performClick()
        onNodeWithTag("tracker-unit").assert(!hasText("cups", substring = true))
        onNodeWithTag("tracker-tag").performTextInput("tea")
        onNodeWithTag("tracker-name").performTextInput("Tea")
        onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(null, calls.draft?.unit?.ifBlank { null })
    }

    @Test fun thePreviewFollowsTheKind() = runComposeUiTest {
        sheet(null)
        onNodeWithTag("tracker-name").performTextInput("Sleep")
        onNodeWithTag("tracker-preview").performScrollTo().assertTextContains("⭐ Sleep").assertTextContains("Added today")
        onNodeWithText("Count").performClick()
        onNodeWithTag("tracker-preview").assertTextContains("2 today")
        onNodeWithText("Value").performClick()
        onNodeWithTag("tracker-unit").performTextInput("h")
        onNodeWithTag("tracker-preview").assertTextContains("⭐ 7.5 h").assertTextContains("Today")
    }

    @Test fun aBlankNamePreviewsAsName() = runComposeUiTest {
        sheet(null)
        onNodeWithTag("tracker-preview").performScrollTo().assertTextContains("⭐ Name")
    }

    @Test fun cancelWhenAdding() = runComposeUiTest {
        val calls = sheet(null)
        onNodeWithText("Archive").assertDoesNotExist()
        onNodeWithText("Restore").assertDoesNotExist()
        onNodeWithText("Cancel").performScrollTo().performClick()
        assertEquals(listOf("cancel"), calls.list)
    }

    @Test fun archiveWhenEditing() = runComposeUiTest {
        val calls = sheet(coffee)
        onNodeWithText("Cancel").assertDoesNotExist()
        onNodeWithText("Restore").assertDoesNotExist()
        onNodeWithText("Archive").performScrollTo().performClick()
        assertEquals(listOf("archive"), calls.list)
    }

    @Test fun restoreWhenArchived() = runComposeUiTest {
        val calls = sheet(coffee.copy(archived = true))
        onNodeWithText("Cancel").assertDoesNotExist()
        onNodeWithText("Archive").assertDoesNotExist()
        onNodeWithText("Restore").performScrollTo().performClick()
        assertEquals(listOf("restore"), calls.list)
    }

    @Test fun saveSendsTheDraft() = runComposeUiTest {
        val calls = sheet(coffee)
        onNodeWithTag("tracker-name").performTextReplacement("Espresso")
        onNodeWithTag("on-board-switch").performScrollTo().performClick()
        onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(TrackerDraft("coffee", "Espresso", "☕", TrackerKind.COUNT, "cups", onBoard = false), calls.draft)
    }

    @Test fun errorsShowBesideTheirFields() = runComposeUiTest {
        var error by androidx.compose.runtime.mutableStateOf<TrackerError?>(TrackerError.TagTaken)
        setContent {
            LatticeTheme { TrackerSheetContent(initial = null, error = error, onChange = {}, onSave = {}, onArchive = {}, onRestore = {}, onCancel = {}) }
        }
        onNodeWithTag("tracker-tag").assertTextContains("That tag is already used by another tracker.")
        error = TrackerError.BlankLabel
        waitForIdle()
        onNodeWithTag("tracker-name").assertTextContains("Enter a name.")
        error = TrackerError.Other
        waitForIdle()
        onNodeWithText("Could not save. Try again.").assertExists()
    }

    @Test fun theSheetOpensWithItsForm() = runComposeUiTest {
        setContent {
            LatticeTheme { TrackerSheet(initial = coffee, error = null, onChange = {}, onSave = {}, onArchive = {}, onRestore = {}, onDismiss = {}) }
        }
        waitForIdle()
        onNodeWithText("Edit tracker").assertExists()
        onNodeWithTag("tracker-name").assertTextContains("Coffee")
    }

    @Test fun aPickSetsTheEmojiAndCloses() = runComposeUiTest {
        val calls = sheet(null, picker = FakePicker)
        onNodeWithTag("emoji-picker").assertDoesNotExist()
        onNodeWithTag("tracker-emoji").assertContentDescriptionEquals("Emoji: ⭐").performClick()
        onNodeWithText("Choose an emoji").assertExists()
        onNodeWithTag("emoji-picker").performClick()
        waitForIdle()
        onNodeWithTag("emoji-picker").assertDoesNotExist()
        onNodeWithTag("tracker-emoji").assertContentDescriptionEquals("Emoji: 🚶")
        onNodeWithTag("tracker-preview").performScrollTo().assertTextContains("🚶 Name")
        onNodeWithTag("tracker-tag").performTextInput("walk")
        onNodeWithTag("tracker-name").performTextInput("Walk")
        onNodeWithText("Save").performScrollTo().performClick()
        assertEquals("🚶", calls.draft?.emoji)
    }

    @Test fun closingChangesNothing() = runComposeUiTest {
        val calls = sheet(coffee, picker = FakePicker)
        onNodeWithTag("tracker-emoji").performClick()
        onNodeWithContentDescription("Close").performClick()
        waitForIdle()
        onNodeWithTag("emoji-picker").assertDoesNotExist()
        onNodeWithTag("tracker-emoji").assertContentDescriptionEquals("Emoji: ☕")
        assertEquals(emptyList(), calls.list)
    }

    @Test fun aPickClearsTheError() = runComposeUiTest {
        val calls = sheet(null, error = TrackerError.Other, picker = FakePicker)
        onNodeWithTag("tracker-emoji").performClick()
        assertEquals(emptyList(), calls.list)
        onNodeWithTag("emoji-picker").performClick()
        assertEquals(listOf("change"), calls.list)
    }

    @Test fun withoutAPickerTheTextFieldStays() = runComposeUiTest {
        val calls = sheet(null)
        onNodeWithTag("tracker-emoji").performTextReplacement("🍎")
        onNodeWithTag("tracker-tag").performTextInput("apple")
        onNodeWithTag("tracker-name").performTextInput("Apple")
        onNodeWithText("Save").performScrollTo().performClick()
        assertEquals("🍎", calls.draft?.emoji)
    }

    @Test fun aTextEmojiCanStillBeChanged() = runComposeUiTest {
        val calls = sheet(coffee.copy(emoji = "abc"), picker = FakePicker)
        onNodeWithTag("tracker-emoji").assertContentDescriptionEquals("Emoji: abc").performClick()
        onNodeWithTag("emoji-picker").performClick()
        waitForIdle()
        onNodeWithText("Save").performScrollTo().performClick()
        assertEquals("🚶", calls.draft?.emoji)
    }

    /** The old text field took 16 characters: one saved that way must not push the name out. */
    @Test fun aLongTextEmojiLeavesTheNameItsRoom() = runComposeUiTest {
        atFontScale(1f) {
            TrackerSheetContent(initial = coffee.copy(emoji = "W".repeat(16)), error = null, onChange = {
            }, onSave = {}, onArchive = {}, onRestore = {}, onCancel = {}, emojiPicker = FakePicker)
        }
        onNodeWithTag("tracker-name").assertWidthIsAtLeast(180.dp)
    }

    @Test fun aBlankEmojiCanStillBeChanged() = runComposeUiTest {
        val calls = sheet(coffee.copy(emoji = ""), picker = FakePicker)
        onNodeWithTag("tracker-emoji")
            .assertContentDescriptionEquals("Emoji: none")
            .assertTextContains("⭐")
            .assertWidthIsAtLeast(56.dp).assertHeightIsAtLeast(56.dp)
            .performClick()
        onNodeWithTag("emoji-picker").performClick()
        waitForIdle()
        onNodeWithText("Save").performScrollTo().performClick()
        assertEquals("🚶", calls.draft?.emoji)
    }

    @Test fun theFormSurvivesThePickerBeingRestored() = runComposeUiTest {
        // Recreation by hand (StateRestorationTester is not implemented on the JVM).
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })
        var shown by mutableStateOf(true)
        val calls = Calls()
        setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                if (shown) {
                    LatticeTheme {
                        TrackerSheetContent(
                            initial = null,
                            error = null,
                            onChange = {},
                            onSave = { calls.draft = it },
                            onArchive = {},
                            onRestore = {},
                            onCancel = {},
                            emojiPicker = FakePicker,
                        )
                    }
                }
            }
        }
        fun recreate() {
            val saved = runOnIdle { registry.performSave() }
            runOnIdle { shown = false }
            waitForIdle()
            runOnIdle {
                registry = SaveableStateRegistry(saved) { true }
                shown = true
            }
            waitForIdle()
        }
        onNodeWithTag("tracker-name").performTextInput("Tea")
        onNodeWithTag("tracker-emoji").performClick()
        onNodeWithTag("emoji-picker").assertExists()
        recreate()
        onNodeWithTag("emoji-picker").assertExists()
        onNodeWithTag("tracker-name").assertTextContains("Tea")
        onNodeWithTag("emoji-picker").performClick()
        waitForIdle()
        recreate()
        onNodeWithTag("emoji-picker").assertDoesNotExist()
        onNodeWithTag("tracker-name").assertTextContains("Tea")
        onNodeWithTag("tracker-emoji").assertContentDescriptionEquals("Emoji: 🚶")
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(results)
        return results.single()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.atFontScale(scale: Float, content: @Composable () -> Unit) {
        setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                Box(Modifier.width(360.dp)) { LatticeTheme { content() } }
            }
        }
    }

    @Test fun nothingIsCutOffAtDoubleTextSize() = runComposeUiTest {
        atFontScale(2f) {
            TrackerSheetContent(initial = coffee.copy(emoji = "🚶"), error = null, onChange = {
            }, onSave = {}, onArchive = {}, onRestore = {}, onCancel = {}, emojiPicker = FakePicker)
        }
        // The emoji is inside its button, whole.
        val emojiText = onNode(hasText("🚶") and hasAnyAncestor(hasTestTag("tracker-emoji")), useUnmergedTree = true)
        val emojiLayout = emojiText.layout()
        assertFalse(emojiLayout.didOverflowHeight, "the emoji is clipped")
        // A lone glyph too wide for its space reports no overflow: compare its own width (CodeRabbit, #190).
        val wants = emojiLayout.multiParagraph.intrinsics.maxIntrinsicWidth
        assertTrue(wants <= emojiLayout.size.width + 0.5f, "the emoji is cut sideways: wants $wants, has ${emojiLayout.size.width}")
        assertEquals(1, emojiLayout.lineCount)
        val button = onNodeWithTag("tracker-emoji").getBoundsInRoot()
        val inner = emojiText.getBoundsInRoot()
        assertTrue(
            inner.left >= button.left && inner.right <= button.right && inner.top >= button.top && inner.bottom <= button.bottom,
            "$inner not in $button",
        )
        // Each kind label is whole, on one line, inside its button.
        val bounds = listOf("Toggle", "Count", "Value").map { title ->
            val text = onNode(hasText(title), useUnmergedTree = true)
            val layout = text.layout()
            assertEquals(1, layout.lineCount, "$title wraps")
            assertFalse(layout.didOverflowHeight, "$title is cut off")
            val holder = onNodeWithText(title).getBoundsInRoot()
            val label = text.getBoundsInRoot()
            assertTrue(
                label.left >= holder.left && label.right <= holder.right && label.top >= holder.top && label.bottom <= holder.bottom,
                "$title: $label not in $holder",
            )
            holder
        }
        // Stacked: one under the other.
        assertTrue(bounds[1].top >= bounds[0].bottom && bounds[2].top >= bounds[1].bottom, "the kinds are not stacked: $bounds")
    }

    @Test fun theKindsStayInARowAtNormalSize() = runComposeUiTest {
        atFontScale(1f) {
            TrackerSheetContent(initial = null, error = null, onChange = {}, onSave = {}, onArchive = {}, onRestore = {}, onCancel = {})
        }
        val tops = listOf("Toggle", "Count", "Value").map { onNodeWithText(it).getBoundsInRoot().top }
        assertEquals(1, tops.toSet().size, "the kinds are stacked: $tops")
    }
}

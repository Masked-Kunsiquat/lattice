package com.lattice.features.journal.photos

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PhotoRowTest {
    private val photos = listOf(PhotoRef("a", 10, 10), PhotoRef("b", 10, 10))

    @Test fun removingAPhotoAsksFirst() = runComposeUiTest {
        val removed = mutableListOf<String>()
        setContent {
            LatticeTheme {
                PhotoRow(
                    photos = photos,
                    adding = false,
                    onAdd = {},
                    onRemove = { removed += it },
                    thumb = { p, _ -> Text("thumb ${p.fileName}") },
                )
            }
        }
        assertEquals(0, onAllNodesWithText("\u2715", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size, "\u2715") // an icon now (#123)
        onNodeWithContentDescription("Remove photo 1 of 2").performClick()
        onNodeWithText("Remove this photo?").assertExists()
        onNodeWithText("Cancel").performClick()
        onNodeWithText("Remove this photo?").assertDoesNotExist()
        assertEquals(emptyList(), removed)

        onNodeWithContentDescription("Remove photo 2 of 2").performClick()
        onNodeWithText("Remove").performClick()
        assertEquals(listOf("b"), removed)
    }

    @Test fun addButtonIsLabelledAndHiddenWithoutAPicker() = runComposeUiTest {
        var adds = 0
        var onAdd by mutableStateOf<(() -> Unit)?>({ adds++ })
        setContent {
            LatticeTheme {
                PhotoRow(photos = emptyList(), adding = false, onAdd = onAdd, onRemove = {}, thumb = { _, _ -> })
            }
        }
        assertEquals(0, onAllNodesWithText("+", useUnmergedTree = true).fetchSemanticsNodes().size) // an icon now (#123)
        onNodeWithContentDescription("Add photos").performClick()
        assertEquals(1, adds)
        onAdd = null
        waitForIdle()
        onNodeWithContentDescription("Add photos").assertDoesNotExist()
    }

    @Test fun noPickerAndNoPhotosHidesTheRow() = runComposeUiTest {
        var photos by mutableStateOf(emptyList<PhotoRef>())
        setContent {
            LatticeTheme {
                PhotoRow(photos = photos, adding = false, onAdd = null, onRemove = {}, thumb = { p, _ -> Text("thumb ${p.fileName}") })
            }
        }
        onNodeWithText("Photos").assertDoesNotExist()
        // Saved photos still show (and can be removed) without a picker.
        photos = this@PhotoRowTest.photos
        waitForIdle()
        onNodeWithText("Photos").assertExists()
        onNodeWithText("thumb a").assertExists()
    }
}

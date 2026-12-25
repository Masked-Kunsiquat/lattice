package com.lattice.features.people.photo

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.photos.PhotoPreview
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.ui.text.uiText
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.photo_could_not_save
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class CropScreenTest {
    private fun preview(): PhotoPreview {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), "png", out)
        return PhotoPreview(out.toByteArray(), 400, 300)
    }

    @Test fun savingAtOnceKeepsThePhotoAsItFirstAppeared() = runComposeUiTest {
        var saved: SquareCrop? = null
        setContent { LatticeTheme { CropScreen("Sam", Stage.Cropping(preview()), null, onSave = { saved = it }, onCancel = {}) } }
        onNodeWithText("Photo of Sam").assertExists()
        onNodeWithTag("photo-save").assertIsEnabled().performClick()
        // The middle square of a 400 x 300 photo.
        assertEquals(SquareCrop(0.125f, 0f, 1f), saved)
    }

    @Test fun backLeavesWithoutSaving() = runComposeUiTest {
        var saved = 0
        var cancelled = 0
        setContent { LatticeTheme { CropScreen("Sam", Stage.Cropping(preview()), null, onSave = { saved++ }, onCancel = { cancelled++ }) } }
        onNodeWithContentDescription("Back").performClick()
        assertEquals(1, cancelled)
        assertEquals(0, saved)
    }

    @Test fun backWhileSavingStays() = runComposeUiTest {
        var cancelled = 0
        setContent {
            LatticeTheme { CropScreen("Sam", Stage.Cropping(preview(), saving = true), null, onSave = {}, onCancel = { cancelled++ }) }
        }
        onNodeWithContentDescription("Back").assertIsNotEnabled().performClick()
        onNodeWithTag("photo-save").assertIsNotEnabled()
        assertEquals(0, cancelled)
        // The crop being saved holds still: what is on screen is what is stored.
        onNodeWithTag("crop-photo").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
    }

    @Test fun aFailedSaveSaysSoOnTheSaveBar() = runComposeUiTest {
        setContent {
            LatticeTheme {
                CropScreen("Sam", Stage.Cropping(preview()), uiText(Res.string.photo_could_not_save), onSave = {}, onCancel = {})
            }
        }
        onNodeWithText("Could not save the photo.").assertExists()
        onNodeWithTag("photo-save").assertIsEnabled()
    }

    @Test fun whileReadingThereIsOnlyBack() = runComposeUiTest {
        var cancelled = 0
        setContent { LatticeTheme { CropScreen("Sam", Stage.Reading, null, onSave = {}, onCancel = { cancelled++ }) } }
        onNodeWithContentDescription("Opening the photo").assertExists()
        onNodeWithTag("photo-save").assertDoesNotExist()
        onNodeWithContentDescription("Back").performClick()
        assertEquals(1, cancelled)
    }
}

package com.lattice.core.ui.photos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.lattice.core.data.photos.PhotoPreview
import com.lattice.core.ui.theme.LatticeTheme
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CropPhotoTest {
    private fun preview(): PhotoPreview {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB), "png", out)
        return PhotoPreview(out.toByteArray(), 400, 300)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.show(state: CropState) = setContent {
        LatticeTheme { Box(Modifier.size(360.dp)) { CropPhoto(preview(), state, Modifier.testTag("crop")) } }
    }

    @Test fun draggingMovesTheCrop() = runComposeUiTest {
        val state = CropState(400, 300)
        show(state)
        // Zoomed in, there is something to move to.
        onNodeWithTag("crop").performTouchInput {
            pinch(center - Offset(20f, 0f), center - Offset(80f, 0f), center + Offset(20f, 0f), center + Offset(80f, 0f))
        }
        waitForIdle()
        assertTrue(state.zoom > 1f, "zoom ${state.zoom}")
        val before = state.crop
        onNodeWithTag("crop").performTouchInput { swipe(center, center + Offset(60f, 0f)) }
        waitForIdle()
        // Dragging the photo right shows more of its left.
        assertTrue(state.crop.left < before.left, "left ${state.crop.left} vs ${before.left}")
        assertEquals(before.top, state.crop.top)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.actionNamed(name: String): () -> Boolean {
        val config = onNodeWithTag("crop").fetchSemanticsNode().config
        val action = config[SemanticsActions.CustomActions].first { it.label == name }
        return { action.action() }
    }

    @Test fun whileItIsSavedNothingMovesIt() = runComposeUiTest {
        val state = CropState(400, 300)
        var enabled by mutableStateOf(false)
        setContent {
            LatticeTheme { Box(Modifier.size(360.dp)) { CropPhoto(preview(), state, Modifier.testTag("crop"), enabled = enabled) } }
        }
        val before = state.crop
        val drag = { onNodeWithTag("crop").performTouchInput { swipe(center, center + Offset(60f, 0f)) } }
        drag()
        waitForIdle()
        assertEquals(before, state.crop)
        assertTrue(SemanticsActions.CustomActions !in onNodeWithTag("crop").fetchSemanticsNode().config)
        // A failed save gives it back.
        enabled = true
        waitForIdle()
        drag()
        waitForIdle()
        assertTrue(state.crop.left < before.left, "left ${state.crop.left} vs ${before.left}")
        assertTrue(SemanticsActions.CustomActions in onNodeWithTag("crop").fetchSemanticsNode().config)
    }

    @Test fun theActionsZoomAndMove() = runComposeUiTest {
        val state = CropState(400, 300)
        show(state)
        waitForIdle()
        actionNamed("Zoom in")()
        waitForIdle()
        assertTrue(state.zoom > 1f)
        val zoomed = state.crop
        actionNamed("Move right")()
        waitForIdle()
        assertTrue(state.crop.left > zoomed.left, "right")
        actionNamed("Move left")()
        waitForIdle()
        assertEquals(zoomed.left, state.crop.left, "left")
        actionNamed("Move down")()
        waitForIdle()
        assertTrue(state.crop.top > zoomed.top, "down")
        actionNamed("Move up")()
        waitForIdle()
        assertEquals(zoomed.top, state.crop.top, "up")
        actionNamed("Zoom out")()
        waitForIdle()
        assertEquals(1f, state.zoom)
    }
}

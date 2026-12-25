package com.lattice.core.ui.photos

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lattice.core.data.photos.PhotoPreview
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.crop_description
import com.lattice.core.ui.resources.crop_move_down
import com.lattice.core.ui.resources.crop_move_left
import com.lattice.core.ui.resources.crop_move_right
import com.lattice.core.ui.resources.crop_move_up
import com.lattice.core.ui.resources.crop_zoom_in
import com.lattice.core.ui.resources.crop_zoom_out
import com.lattice.core.ui.theme.Spacing
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** One zoom action: a quarter more or less. */
private const val ZOOM_STEP = 1.25f

/** One move action: a tenth of the window. */
private const val MOVE_STEP = 0.1f

/**
 * [preview] under a round window, the rest dimmed. Drag to move, pinch to zoom; [state] holds the
 * result. Black behind, as the photo viewer: the photo is the only colour. TalkBack gets the same
 * as actions (zoom in and out, move four ways). The photo is decoded from [PhotoPreview.bytes]
 * here and kept nowhere else. With [enabled] false (while it is saved) the crop holds still.
 */
@Composable
fun CropPhoto(preview: PhotoPreview, state: CropState, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val bitmap = remember(preview) { runCatching { preview.bytes.decodeToImageBitmap() }.getOrNull() }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val margin = with(LocalDensity.current) { Spacing.screen.toPx() }
    val windowPx = (minOf(box.width, box.height) - 2 * margin).coerceAtLeast(0f)
    val currentWindow by rememberUpdatedState(windowPx)
    val ring = with(LocalDensity.current) { 2.dp.toPx() }

    val description = stringResource(Res.string.crop_description)
    val zoomIn = stringResource(Res.string.crop_zoom_in)
    val zoomOut = stringResource(Res.string.crop_zoom_out)
    val moveLeft = stringResource(Res.string.crop_move_left)
    val moveRight = stringResource(Res.string.crop_move_right)
    val moveUp = stringResource(Res.string.crop_move_up)
    val moveDown = stringResource(Res.string.crop_move_down)

    fun act(zoomBy: Float, pan: Offset): Boolean {
        state.transform(zoomBy, pan * currentWindow, currentWindow)
        return true
    }

    Canvas(
        modifier
            .background(Color.Black)
            .clipToBounds()
            .onSizeChanged { box = it }
            .pointerInput(state, enabled) {
                if (!enabled) return@pointerInput
                detectTransformGestures { _, pan, zoom, _ -> state.transform(zoom, pan, currentWindow) }
            }
            .semantics {
                contentDescription = description
                if (!enabled) return@semantics
                // "Move right" moves the window right over the photo, so the photo moves left.
                customActions = listOf(
                    CustomAccessibilityAction(zoomIn) { act(ZOOM_STEP, Offset.Zero) },
                    CustomAccessibilityAction(zoomOut) { act(1f / ZOOM_STEP, Offset.Zero) },
                    CustomAccessibilityAction(moveLeft) { act(1f, Offset(MOVE_STEP, 0f)) },
                    CustomAccessibilityAction(moveRight) { act(1f, Offset(-MOVE_STEP, 0f)) },
                    CustomAccessibilityAction(moveUp) { act(1f, Offset(0f, MOVE_STEP)) },
                    CustomAccessibilityAction(moveDown) { act(1f, Offset(0f, -MOVE_STEP)) },
                )
            }
            .fillMaxSize(),
    ) {
        if (windowPx <= 0f) return@Canvas
        val window = Rect(Offset((size.width - windowPx) / 2f, (size.height - windowPx) / 2f), Size(windowPx, windowPx))
        val placed = state.placement(windowPx)
        if (bitmap != null) {
            val origin = window.topLeft + placed.offset
            drawImage(
                image = bitmap,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(bitmap.width, bitmap.height),
                dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                dstSize = IntSize((state.photoWidth * placed.scale).roundToInt(), (state.photoHeight * placed.scale).roundToInt()),
                filterQuality = FilterQuality.Medium,
            )
        }
        val outside = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            addOval(window)
        }
        drawPath(outside, Color.Black.copy(alpha = 0.6f))
        drawCircle(Color.White, radius = windowPx / 2f, center = window.center, style = Stroke(ring))
    }
}

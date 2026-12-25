package com.lattice.core.ui.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.lattice.core.data.photos.SquareCrop

/** Where the photo is drawn under a window [windowPx] wide: [offset] of its top-left from the window's, at [scale] px per photo px. */
class CropPlacement(val offset: Offset, val scale: Float)

/**
 * The zoom (1 to [MAX_ZOOM]) and position of a photo under a round window, such that the photo
 * always covers the window. At 1 the window shows the photo's shorter edge whole; at z it shows
 * 1/z of it.
 *
 * Nothing here is in screen pixels: the crop is kept as the fractions [SquareCrop] saves, so a
 * rotation, or any other new window size, changes nothing about it. [crop] is the square the
 * window shows, and [placement] is where to draw the photo so that it does.
 */
class CropState(val photoWidth: Int, val photoHeight: Int, zoom: Float = 1f, left: Float? = null, top: Float? = null) {
    private val shorter = minOf(photoWidth, photoHeight).coerceAtLeast(1).toFloat()
    private val width = photoWidth.coerceAtLeast(1).toFloat()
    private val height = photoHeight.coerceAtLeast(1).toFloat()

    /** 1 (the whole shorter edge) to [MAX_ZOOM]. */
    var zoom by mutableFloatStateOf(zoom.coerceIn(1f, MAX_ZOOM))
        private set

    /** The crop's left and top edges, as fractions of the photo's width and height. */
    private var leftFraction by mutableFloatStateOf(left ?: ((width - shorter / this.zoom) / 2f / width))
    private var topFraction by mutableFloatStateOf(top ?: ((height - shorter / this.zoom) / 2f / height))

    init {
        keepCovering()
    }

    /** The square the window shows: edges as fractions of the photo, side as a fraction of its shorter edge. */
    val crop: SquareCrop get() = SquareCrop(leftFraction, topFraction, 1f / zoom)

    /**
     * Zooms by [zoomBy] about the middle of the window and moves the photo with the finger by
     * [panBy] (screen pixels, in a window [windowPx] wide), then keeps the photo covering the window.
     */
    fun transform(zoomBy: Float, panBy: Offset, windowPx: Float) {
        if (windowPx <= 0f) return
        val oldSide = shorter / zoom
        val centreX = leftFraction * width + oldSide / 2f
        val centreY = topFraction * height + oldSide / 2f
        zoom = (zoom * zoomBy).coerceIn(1f, MAX_ZOOM)
        val side = shorter / zoom
        // The window shows `side` photo px across `windowPx` screen px; a finger moving right pulls the photo right.
        val perScreenPx = side / windowPx
        leftFraction = (centreX - side / 2f - panBy.x * perScreenPx) / width
        topFraction = (centreY - side / 2f - panBy.y * perScreenPx) / height
        keepCovering()
    }

    /** How the photo is drawn so that a window [windowPx] wide shows exactly [crop]. */
    fun placement(windowPx: Float): CropPlacement {
        val scale = windowPx * zoom / shorter
        return CropPlacement(Offset(-leftFraction * width * scale, -topFraction * height * scale), scale)
    }

    private fun keepCovering() {
        val side = shorter / zoom
        leftFraction = leftFraction.coerceIn(0f, ((width - side) / width).coerceAtLeast(0f))
        topFraction = topFraction.coerceIn(0f, ((height - side) / height).coerceAtLeast(0f))
    }

    companion object {
        /** Saves the photo's size, zoom and position. */
        val Saver: Saver<CropState, Any> = listSaver(
            save = { listOf(it.photoWidth, it.photoHeight, it.zoom, it.leftFraction, it.topFraction) },
            restore = { CropState(it[0] as Int, it[1] as Int, it[2] as Float, it[3] as Float, it[4] as Float) },
        )
    }
}

/** A [CropState] for a photo of this size, kept across a rotation. */
@Composable
fun rememberCropState(photoWidth: Int, photoHeight: Int): CropState =
    rememberSaveable(photoWidth, photoHeight, saver = CropState.Saver) { CropState(photoWidth, photoHeight) }

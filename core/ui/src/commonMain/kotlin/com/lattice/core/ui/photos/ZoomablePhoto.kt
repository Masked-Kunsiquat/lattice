package com.lattice.core.ui.photos

import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import com.lattice.core.data.model.PhotoRef

/** The most a photo can be zoomed, in the viewer and under the crop window. */
const val MAX_ZOOM = 5f

/**
 * One photo that pinches to zoom (up to [MAX_ZOOM]) and pans while zoomed, never past its own
 * edges; a one-finger drag goes to a parent (a pager) until it is zoomed. [onZoomed] says when it
 * is zoomed and when it stops being (also when it leaves composition). [image] draws the photo
 * (`ContentScale.Fit`, filling the space): a seam for tests.
 */
@Composable
fun ZoomablePhoto(
    photo: PhotoRef,
    description: String?,
    onZoomed: (Boolean) -> Unit,
    image: @Composable (photo: PhotoRef, contentDescription: String?, modifier: Modifier) -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val transform = rememberTransformableState { _, zoomChange, panChange, _ ->
        // Zooms about the page center (the centroid is not used).
        scale = (scale * zoomChange).coerceIn(1f, MAX_ZOOM)
        // Pan no further than the zoomed photo overflows the page on each side.
        val max = panLimit(size, photo.width, photo.height, scale)
        val next = offset + panChange
        offset = Offset(next.x.coerceIn(-max.x, max.x), next.y.coerceIn(-max.y, max.y))
    }
    val isZoomed = scale > 1f
    val currentOnZoomed by rememberUpdatedState(onZoomed)
    LaunchedEffect(isZoomed) { currentOnZoomed(isZoomed) }
    DisposableEffect(Unit) { onDispose { currentOnZoomed(false) } }
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { size = it }
            // A one-finger drag pans only while zoomed; otherwise it goes to the pager.
            .transformable(transform, canPan = { scale > 1f }),
    ) {
        image(
            photo,
            description,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}

/**
 * How far a photo shown with `ContentScale.Fit` on a [page] can pan each way at [scale]: half of
 * what the zoomed, fitted photo overflows the page by, and 0 on an axis it does not overflow (it
 * stays centered). An unknown photo size counts as filling the page.
 */
internal fun panLimit(page: IntSize, photoWidth: Int, photoHeight: Int, scale: Float): Offset {
    if (page.width <= 0 || page.height <= 0) return Offset.Zero
    val (fittedW, fittedH) = if (photoWidth <= 0 || photoHeight <= 0) {
        page.width.toFloat() to page.height.toFloat()
    } else {
        val fit = minOf(page.width.toFloat() / photoWidth, page.height.toFloat() / photoHeight)
        photoWidth * fit to photoHeight * fit
    }
    return Offset(
        ((fittedW * scale - page.width) / 2f).coerceAtLeast(0f),
        ((fittedH * scale - page.height) / 2f).coerceAtLeast(0f),
    )
}

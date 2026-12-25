package com.lattice.core.ui.photos

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals

class ZoomablePhotoTest {
    @Test fun panningStopsAtTheFittedPhotosEdges() {
        val page = androidx.compose.ui.unit.IntSize(1080, 1800)
        // A wide photo fits as 1080 x 270: at 5x it overflows across, but 1350 px is still shorter than the page.
        assertEquals(Offset((1080f * 5 - 1080) / 2, 0f), panLimit(page, 2048, 512, 5f))
        // Zoomed far enough, it overflows vertically too, only by the photo's own height.
        assertEquals(Offset((1080f * 8 - 1080) / 2, (270f * 8 - 1800) / 2), panLimit(page, 2048, 512, 8f))
        assertEquals(Offset.Zero, panLimit(page, 2048, 512, 1f))
        // Unknown size: the page itself.
        assertEquals(Offset(540f, 900f), panLimit(page, 0, 0, 2f))
    }
}

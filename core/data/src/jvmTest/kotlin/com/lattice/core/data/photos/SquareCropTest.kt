package com.lattice.core.data.photos

import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SquareCropTest {
    private val edge = 2048

    /** The crop at the far edge of the preview of a [width] x [height] photo, as the crop step reports it. */
    private fun farEdge(width: Int, height: Int): SquareCrop {
        val scale = minOf(1f, edge.toFloat() / maxOf(width, height))
        val w = (width * scale).roundToInt().toFloat()
        val h = (height * scale).roundToInt().toFloat()
        val side = minOf(w, h)
        return SquareCrop((w - side) / w, (h - side) / h, 1f)
    }

    /** The preview's rounding put the far edge of a 12000 x 8000 photo 1.95 px outside it. */
    @Test fun theFarEdgeOfAnyPhotoCanBeSaved() {
        for ((w, h) in listOf(12000 to 8000, 16320 to 12240, 9000 to 1000, 4000 to 3000, 400 to 300, 2049 to 2048)) {
            assertTrue(farEdge(w, h).fitsIn(w, h, edge), "$w x $h")
            assertTrue(farEdge(h, w).fitsIn(h, w, edge), "$h x $w")
        }
    }

    @Test fun aSquareOutsideThePhotoIsRefused() {
        assertFalse(SquareCrop(0.5f, 0f, 1f).fitsIn(4000, 3000, edge))
        assertFalse(SquareCrop(0f, 0.01f, 1f).fitsIn(4000, 3000, edge))
        assertFalse(SquareCrop(-0.1f, 0f, 0.5f).fitsIn(4000, 3000, edge))
        assertFalse(SquareCrop(0f, 0f, 0f).fitsIn(4000, 3000, edge))
        assertFalse(SquareCrop(0f, 0f, Float.NaN).fitsIn(4000, 3000, edge))
    }
}

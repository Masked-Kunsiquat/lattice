package com.lattice.core.ui.photos

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.geometry.Offset
import com.lattice.core.data.photos.SquareCrop
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CropStateTest {
    private val eps = 1e-5f
    private fun assertNear(expected: Float, actual: Float, what: String = "") =
        assertTrue(kotlin.math.abs(expected - actual) < eps * maxOf(1f, kotlin.math.abs(expected)), "$what expected $expected but was $actual")

    private fun assertCrop(left: Float, top: Float, side: Float, crop: SquareCrop) {
        assertNear(left, crop.left, "left")
        assertNear(top, crop.top, "top")
        assertNear(side, crop.side, "side")
    }

    @Test fun itStartsAsTheMiddleSquare() {
        // 400 x 300: a 300 px square, 50 px in from each side.
        assertCrop(0.125f, 0f, 1f, CropState(400, 300).crop)
        // 300 x 400: the same, standing.
        assertCrop(0f, 0.125f, 1f, CropState(300, 400).crop)
        assertCrop(0f, 0f, 1f, CropState(500, 500).crop)
    }

    @Test fun zoomStopsAtFive() {
        val s = CropState(400, 300)
        s.transform(zoomBy = 100f, panBy = Offset.Zero, windowPx = 300f)
        assertNear(5f, s.zoom)
        assertNear(0.2f, s.crop.side)
        s.transform(zoomBy = 0.0001f, panBy = Offset.Zero, windowPx = 300f)
        assertNear(1f, s.zoom)
        assertNear(1f, s.crop.side)
    }

    @Test fun zoomingKeepsTheMiddleOfTheWindow() {
        val s = CropState(400, 300)
        s.transform(2f, Offset.Zero, 300f)
        // The crop is 150 px: centered on (200, 150) it starts at (125, 75).
        assertCrop(125f / 400f, 75f / 300f, 0.5f, s.crop)
    }

    @Test fun thePhotoAlwaysCoversTheWindow() {
        for ((w, h) in listOf(400 to 300, 300 to 400, 2048 to 512, 512 to 2048, 500 to 500)) {
            for (zoom in listOf(1f, 1.5f, 2f, 3.7f, 5f)) {
                for (pan in listOf(Offset(1e6f, 1e6f), Offset(-1e6f, -1e6f), Offset(1e6f, -1e6f), Offset(-1e6f, 1e6f))) {
                    val s = CropState(w, h)
                    s.transform(zoom, Offset.Zero, 300f)
                    s.transform(1f, pan, 300f)
                    val sidePx = s.crop.side * minOf(w, h)
                    val leftPx = s.crop.left * w
                    val topPx = s.crop.top * h
                    assertTrue(leftPx > -eps && leftPx + sidePx < w + 0.01f, "$w x $h at $zoom: left $leftPx side $sidePx")
                    assertTrue(topPx > -eps && topPx + sidePx < h + 0.01f, "$w x $h at $zoom: top $topPx side $sidePx")
                }
            }
        }
        // Large pans end at the edges, exactly.
        val s = CropState(400, 300)
        s.transform(2f, Offset.Zero, 300f)
        s.transform(1f, Offset(1e6f, 1e6f), 300f)
        assertCrop(0f, 0f, 0.5f, s.crop)
        s.transform(1f, Offset(-1e6f, -1e6f), 300f)
        assertCrop(250f / 400f, 150f / 300f, 0.5f, s.crop)
    }

    @Test fun panningRightShowsMoreOfTheLeft() {
        val s = CropState(400, 300)
        s.transform(2f, Offset.Zero, 300f)
        val before = s.crop.left
        // The 300 px window shows 150 photo px: 2 px of window per photo px, so 20 px is 10 photo px.
        s.transform(1f, Offset(20f, 0f), 300f)
        assertNear(before - 10f / 400f, s.crop.left)
        s.transform(1f, Offset(0f, -40f), 300f)
        assertNear(75f / 300f + 20f / 300f, s.crop.top)
    }

    @Test fun aPanMeansTheSameWhateverTheWindowSize() {
        val a = CropState(400, 300).also {
            it.transform(2f, Offset.Zero, 300f)
            it.transform(1f, Offset(20f, 10f), 300f)
        }
        // Twice the window shows each photo px twice as big: twice the finger travel, the same move.
        val b = CropState(400, 300).also {
            it.transform(2f, Offset.Zero, 600f)
            it.transform(1f, Offset(40f, 20f), 600f)
        }
        assertCrop(a.crop.left, a.crop.top, a.crop.side, b.crop)
    }

    @Test fun theWindowShowsExactlyTheSquareThatIsSaved() {
        for ((w, h) in listOf(400 to 300, 300 to 400, 1000 to 1000)) {
            for (windowPx in listOf(300f, 480f, 1080f)) {
                val s = CropState(w, h)
                s.transform(2.5f, Offset(13f, -7f), windowPx)
                val shown = s.placement(windowPx)
                val crop = s.crop
                // The photo pixel under the window's top-left corner, and the span of the window, are the crop.
                assertNear(crop.left * w, -shown.offset.x / shown.scale, "left")
                assertNear(crop.top * h, -shown.offset.y / shown.scale, "top")
                assertNear(crop.side * minOf(w, h), windowPx / shown.scale, "side")
            }
        }
    }

    @Test fun aRotationKeepsTheCrop() {
        val s = CropState(400, 300)
        s.transform(3f, Offset(30f, 20f), 300f)
        val before = s.crop
        // The window gets another size: nothing about the crop is in pixels.
        assertEquals(before, s.crop)
        s.placement(520f)
        assertEquals(before, s.crop)
    }

    @Test fun aSavedStateRestoresTheSameCrop() {
        val s = CropState(400, 300)
        s.transform(3f, Offset(30f, -20f), 300f)
        val saved = with(CropState.Saver) { SaverScope { true }.save(s) }!!
        val back = CropState.Saver.restore(saved)!!
        assertEquals(s.crop, back.crop)
        assertEquals(s.zoom, back.zoom)
        // And it still behaves like the original.
        s.transform(1f, Offset(5f, 5f), 300f)
        back.transform(1f, Offset(5f, 5f), 300f)
        assertEquals(s.crop, back.crop)
    }
}

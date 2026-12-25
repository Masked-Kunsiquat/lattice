package com.lattice.core.ui.components.face

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.core.ui.theme.darkMoodFaceColors
import com.lattice.core.ui.theme.lightMoodFaceColors
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The drawn styles (#132). Emoji is the phone's own font, which a headless test cannot rely on, so it is only measured. */
@OptIn(ExperimentalTestApi::class)
class MoodFaceTest {
    private val drawn = MoodFaceStyle.entries.filter { it != MoodFaceStyle.EMOJI }

    private fun tag(style: MoodFaceStyle, face: Face) = "${style.name}-${face.name}"

    /** Every style's five faces in a column of rows, each on the screen background, captured as images. */
    private fun render(
        size: Int,
        dark: Boolean,
        styles: List<MoodFaceStyle> = drawn,
        progressSteps: List<Float> = listOf(1f),
    ): List<Map<String, ImageBitmap>> {
        val shots = mutableListOf<Map<String, ImageBitmap>>()
        runComposeUiTest {
            var progress by mutableStateOf(progressSteps.first())
            setContent {
                LatticeTheme(darkTheme = dark, dynamicColor = false) {
                    Column {
                        for (style in styles) {
                            Row {
                                for (face in Face.entries) {
                                    Box(Modifier.testTag(tag(style, face)).background(MaterialTheme.colorScheme.background)) {
                                        MoodFace(face, size.dp, progress = progress, style = style)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            for (step in progressSteps) {
                progress = step
                waitForIdle()
                shots += buildMap {
                    for (style in styles) for (face in Face.entries) put(tag(style, face), onNodeWithTag(tag(style, face)).captureToImage())
                }
            }
        }
        return shots
    }

    private fun near(a: Color, b: Color, tol: Float) =
        abs(a.red - b.red) < tol && abs(a.green - b.green) < tol && abs(a.blue - b.blue) < tol

    private fun ImageBitmap.count(x: IntRange, y: IntRange, tol: Float, test: (Color) -> Boolean): Int {
        val m = toPixelMap()
        var n = 0
        for (px in x) for (py in y) if (test(m[px, py])) n++
        return n
    }

    @Test fun everyStyleDrawsEveryFace() {
        for (size in listOf(18, 40, 64)) {
            for (dark in listOf(true, false)) {
                val images = render(size, dark).single()
                val colours = if (dark) darkMoodFaceColors else lightMoodFaceColors
                for (style in drawn) {
                    for (face in Face.entries) {
                        val img = images.getValue(tag(style, face))
                        val m = img.toPixelMap()
                        val background = m[0, 0]
                        val differing = img.count(0 until size, 0 until size, 0f) { !near(it, background, 0.02f) }
                        assertTrue(differing >= 20, "$style $face at $size dp (dark=$dark) has only $differing pixels")
                        if (size == 18) {
                            val feature = if (style == MoodFaceStyle.LINE) colours.line(face) else colours.ink(face)
                            // Below the 24 dp mark, eyes and a mouth still show: some feature colour above the middle and below.
                            val columns = (size * 22 / 100) until (size * 78 / 100)
                            val above = img.count(columns, (size * 25 / 100) until (size * 50 / 100), 0f) { near(it, feature, 0.2f) }
                            val below = img.count(columns, (size * 55 / 100) until (size * 88 / 100), 0f) { near(it, feature, 0.2f) }
                            assertTrue(above >= 4, "$style $face at 18 dp (dark=$dark): $above feature pixels in the eyes")
                            assertTrue(below >= 4, "$style $face at 18 dp (dark=$dark): $below feature pixels in the mouth")
                        }
                    }
                }
            }
        }
    }

    /** CodeRabbit on #188: a see-through inside lost its contrast on the selected face's highlight. */
    @Test fun theInsideOfAFaceIgnoresWhatIsBehindIt() = runComposeUiTest {
        val hosts = listOf(Color.Black, Color.White, Color(0xFFF59E0B))
        setContent {
            LatticeTheme(darkTheme = true, dynamicColor = false) {
                Column {
                    hosts.forEachIndexed { i, host ->
                        Row {
                            for (style in drawn) Box(Modifier.testTag("$style-$i").background(host)) { MoodFace(Face.MEH, 50.dp, style = style) }
                        }
                    }
                }
            }
        }
        for (style in drawn) {
            // Between the eyes and the mouth: only the face's inside.
            val inside = hosts.indices.map { onNodeWithTag("$style-$it").captureToImage().toPixelMap()[25, 27] }
            assertEquals(1, inside.toSet().size, "$style lets its host show through: $inside")
        }
    }

    @Test fun facesOfAStyleDiffer() {
        val images = render(64, dark = true).single()
        for (style in drawn) {
            val all = Face.entries.associateWith { images.getValue(tag(style, it)).toPixelMap().buffer.toList() }
            for (a in Face.entries) {
                for (b in Face.entries) {
                    if (a < b) {
                        assertNotEquals(all.getValue(a), all.getValue(b), "$style: $a and $b look the same")
                    }
                }
            }
        }
    }

    @Test fun theMouthOpensWithProgress() {
        for (style in drawn) {
            val (flat, done) = render(64, dark = true, styles = listOf(style), progressSteps = listOf(0f, 1f))
            // Good's mouth is a plain curve (no tongue), so only the path itself can change it; great adds an open mouth.
            for (face in listOf(Face.GOOD, Face.GREAT)) {
                val a = flat.getValue(tag(style, face)).toPixelMap()
                val b = done.getValue(tag(style, face)).toPixelMap()
                // Above the middle (the eyes) the two match; below it (the mouth) they differ.
                var upperDiffers = 0
                var lowerDiffers = 0
                for (x in 0 until 64) for (y in 0 until 64) if (a[x, y] != b[x, y]) if (y < 32) upperDiffers++ else lowerDiffers++
                assertEquals(0, upperDiffers, "$style: the eyes moved with progress")
                assertTrue(lowerDiffers > 40, "$style $face: the mouth did not open ($lowerDiffers pixels)")
            }
        }
    }

    private fun emojiAt(fontScale: Float): ImageBitmap {
        lateinit var image: ImageBitmap
        runComposeUiTest {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = fontScale)) {
                    LatticeTheme(darkTheme = true, dynamicColor = false) {
                        Box(Modifier.testTag("emoji")) { MoodFace(Face.GREAT, 40.dp, style = MoodFaceStyle.EMOJI) }
                    }
                }
            }
            onNodeWithTag("emoji").assertWidthIsEqualTo(40.dp).assertHeightIsEqualTo(40.dp)
            image = onNodeWithTag("emoji").captureToImage()
        }
        return image
    }

    /** The columns and rows that hold any drawn pixel. */
    private fun extent(image: ImageBitmap): Pair<IntRange, IntRange> {
        val m = image.toPixelMap()
        val drawnAt = (0 until m.width).flatMap { x -> (0 until m.height).filter { y -> m[x, y].alpha > 0f }.map { x to it } }
        return drawnAt.minOf { it.first }..drawnAt.maxOf { it.first } to drawnAt.minOf { it.second }..drawnAt.maxOf { it.second }
    }

    @Test fun emojiKeepsItsBoxWithLargeText() {
        // The box is 40 dp at font scale 2, and the glyph is drawn the same size as at scale 1: it is sized in dp.
        val large = emojiAt(2f)
        val normal = emojiAt(1f)
        // The glyph's extent is the same: sized in sp it would be twice as big and fill the whole box.
        assertEquals(extent(normal), extent(large))
        assertTrue(extent(large).let { (x, y) -> x.first > 0 && x.last < 39 && y.first > 0 && y.last < 39 }, "the glyph touches the box edge")
    }
}

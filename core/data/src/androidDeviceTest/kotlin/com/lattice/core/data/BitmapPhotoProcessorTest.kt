package com.lattice.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.lattice.core.data.photos.BitmapPhotoProcessor
import com.lattice.core.data.photos.SquareCrop
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Test

class BitmapPhotoProcessorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val temp = mutableListOf<File>()
    private val processor = BitmapPhotoProcessor()

    @After
    fun cleanUp() {
        temp.forEach { it.delete() }
    }

    private fun jpeg(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFF3366CC.toInt())
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    /** Writes [source] to a temp file, lets [edit] set EXIF tags on it, and returns the new bytes. */
    private fun withExif(source: ByteArray, edit: (ExifInterface) -> Unit): ByteArray {
        val file = File.createTempFile("exif", ".jpg", context.cacheDir)
        temp += file
        file.writeBytes(source)
        val exif = ExifInterface(file)
        edit(exif)
        exif.saveAttributes()
        return file.readBytes()
    }

    private fun size(bytes: ByteArray): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return options.outWidth to options.outHeight
    }

    @Test
    fun largeImageShrinksTo2048() {
        val result = assertNotNull(processor.process(jpeg(4000, 3000)))
        assertEquals(2048, result.width)
        assertEquals(1536, result.height)
        assertEquals(2048 to 1536, size(result.full))
    }

    @Test
    fun smallImageIsNotEnlarged() {
        val result = assertNotNull(processor.process(jpeg(800, 600)))
        assertEquals(800, result.width)
        assertEquals(600, result.height)
    }

    @Test
    fun thumbIs256OnTheLongestEdge() {
        val result = assertNotNull(processor.process(jpeg(1200, 800)))
        assertEquals(256 to 171, size(result.thumb))
    }

    @Test
    fun exifRotationIsApplied() {
        val tagged = withExif(jpeg(400, 200)) {
            it.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
        }
        val result = assertNotNull(processor.process(tagged))
        assertEquals(200, result.width)
        assertEquals(400, result.height)
        assertEquals(200 to 400, size(result.full))
    }

    @Test
    fun metadataIsStripped() {
        val tagged = withExif(jpeg(400, 200)) {
            it.setLatLong(48.85, 2.35)
            it.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
        }
        assertNotNull(ExifInterface(ByteArrayInputStream(tagged)).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        val result = assertNotNull(processor.process(tagged))
        for (bytes in listOf(result.full, result.thumb)) {
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
            // Undefined (0) or normal (1) both mean "draw as is"; a rotation tag must not survive.
            val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            assertTrue(orientation == ExifInterface.ORIENTATION_UNDEFINED || orientation == ExifInterface.ORIENTATION_NORMAL)
        }
    }

    @Test
    fun garbageIsRefused() {
        assertNull(processor.process(Random(1).nextBytes(5000)))
        assertNull(processor.process(ByteArray(0)))
    }

    @Test
    fun sampledLargeImageScalesExactly() {
        // 5000 wide decodes at sample size 2 (2500x500), then scales by 0.8192: 500 * 0.8192 = 409.6 -> 410.
        val result = assertNotNull(processor.process(jpeg(5000, 1000)))
        assertEquals(2048, result.width)
        assertEquals(410, result.height)
        assertEquals(2048 to 410, size(result.full))
    }

    @Test
    fun exact2048EdgeStays2048() {
        val result = assertNotNull(processor.process(jpeg(2048, 1024)))
        assertEquals(2048, result.width)
        assertEquals(1024, result.height)
    }

    /** 80x40 with quadrants red (top-left), green (top-right), blue (bottom-left), yellow (bottom-right). */
    private fun quadrants(): ByteArray {
        val bitmap = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888)
        for (x in 0 until 80) {
            for (y in 0 until 40) {
                bitmap.setPixel(
                    x,
                    y,
                    when {
                        x < 40 && y < 20 -> Color.RED
                        x >= 40 && y < 20 -> Color.GREEN
                        x < 40 -> Color.BLUE
                        else -> Color.YELLOW
                    },
                )
            }
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    private fun name(color: Int): String = when {
        Color.red(color) > 200 && Color.green(color) < 80 && Color.blue(color) < 80 -> "red"
        Color.green(color) > 150 && Color.red(color) < 80 && Color.blue(color) < 80 -> "green"
        Color.blue(color) > 200 && Color.red(color) < 80 && Color.green(color) < 80 -> "blue"
        Color.red(color) > 200 && Color.green(color) > 200 && Color.blue(color) < 80 -> "yellow"
        else -> "other"
    }

    /** Colours at the centres of the output's four quadrants: top-left, top-right, bottom-left, bottom-right. */
    private fun corners(bytes: ByteArray): List<String> {
        val bitmap = assertNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        val w = bitmap.width
        val h = bitmap.height
        val result = listOf(w / 4 to h / 4, 3 * w / 4 to h / 4, w / 4 to 3 * h / 4, 3 * w / 4 to 3 * h / 4)
            .map { (x, y) -> name(bitmap.getPixel(x, y)) }
        bitmap.recycle()
        return result
    }

    private fun orientedCorners(orientation: Int): List<String> {
        val tagged = withExif(jpegFromPng(quadrants())) {
            it.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
        }
        return corners(assertNotNull(processor.process(tagged)).full)
    }

    private fun jpegFromPng(png: ByteArray): ByteArray {
        val bitmap = BitmapFactory.decodeByteArray(png, 0, png.size)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    @Test
    fun rotate90MovesTopLeftToTopRight() {
        // Clockwise quarter turn: red TL -> TR, green TR -> BR, blue BL -> TL, yellow BR -> BL.
        assertEquals(listOf("blue", "red", "yellow", "green"), orientedCorners(ExifInterface.ORIENTATION_ROTATE_90))
    }

    @Test
    fun transposeKeepsTopLeftAndSwapsTheOthersAcrossTheDiagonal() {
        assertEquals(listOf("red", "blue", "green", "yellow"), orientedCorners(ExifInterface.ORIENTATION_TRANSPOSE))
    }

    @Test
    fun transverseMovesTopLeftToBottomRight() {
        assertEquals(listOf("yellow", "green", "blue", "red"), orientedCorners(ExifInterface.ORIENTATION_TRANSVERSE))
    }

    @Test
    fun transparentPngBecomesWhiteNotBlack() {
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.TRANSPARENT)
        val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        val result = assertNotNull(processor.process(png))
        val decoded = assertNotNull(BitmapFactory.decodeByteArray(result.full, 0, result.full.size))
        val pixel = decoded.getPixel(50, 50)
        decoded.recycle()
        assertTrue(Color.red(pixel) > 240 && Color.green(pixel) > 240 && Color.blue(pixel) > 240)
    }

    // --- Square crops (#128) ---

    private val quadrantColors = intArrayOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW) // TL, TR, BL, BR

    private fun quadrantOf(x: Int, y: Int, width: Int, height: Int): Int =
        (if (y < height / 2) 0 else 2) + (if (x < width / 2) 0 else 1)

    /**
     * A JPEG whose upright view is [uprightWidth] x [uprightHeight] with four coloured quadrants,
     * stored the way a camera would for EXIF [orientation] (1 to 8): raw pixels are placed by the
     * EXIF specification's table, not by the app's own matrices.
     */
    private fun quadrantJpeg(uprightWidth: Int, uprightHeight: Int, orientation: Int): ByteArray {
        val turned = orientation in 5..8
        val rawWidth = if (turned) uprightHeight else uprightWidth
        val rawHeight = if (turned) uprightWidth else uprightHeight
        val raw = Bitmap.createBitmap(rawWidth, rawHeight, Bitmap.Config.ARGB_8888)
        for (ry in 0 until rawHeight) {
            for (rx in 0 until rawWidth) {
                val (ux, uy) = when (orientation) {
                    1 -> rx to ry
                    2 -> (rawWidth - 1 - rx) to ry
                    3 -> (rawWidth - 1 - rx) to (rawHeight - 1 - ry)
                    4 -> rx to (rawHeight - 1 - ry)
                    5 -> ry to rx
                    6 -> (rawHeight - 1 - ry) to rx
                    7 -> (rawHeight - 1 - ry) to (rawWidth - 1 - rx)
                    else -> ry to (rawWidth - 1 - rx)
                }
                raw.setPixel(rx, ry, quadrantColors[quadrantOf(ux, uy, uprightWidth, uprightHeight)])
            }
        }
        val out = ByteArrayOutputStream()
        raw.compress(Bitmap.CompressFormat.JPEG, 100, out)
        raw.recycle()
        return withExif(out.toByteArray()) { it.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString()) }
    }

    private fun near(expected: Int, actual: Int): Boolean =
        kotlin.math.abs(Color.red(expected) - Color.red(actual)) < 48 &&
            kotlin.math.abs(Color.green(expected) - Color.green(actual)) < 48 &&
            kotlin.math.abs(Color.blue(expected) - Color.blue(actual)) < 48

    @Test
    fun theCropMatchesInEveryOrientation() {
        for (orientation in 1..8) {
            val source = quadrantJpeg(400, 300, orientation)
            // The upright top-left quarter: a 150 px square at the corner, inside the red quadrant.
            val result = assertNotNull(processor.processSquare(source, SquareCrop(0f, 0f, 0.5f)), "orientation $orientation")
            val decoded = assertNotNull(BitmapFactory.decodeByteArray(result.full, 0, result.full.size))
            for ((x, y) in listOf(0.2f to 0.2f, 0.5f to 0.5f, 0.8f to 0.8f)) {
                val pixel = decoded.getPixel((decoded.width * x).toInt(), (decoded.height * y).toInt())
                assertTrue(near(Color.RED, pixel), "orientation $orientation: ${Integer.toHexString(pixel)} is not red")
            }
            decoded.recycle()
            // The bottom-right of the upright photo is the yellow one: the crop's fractions follow it.
            val corner = assertNotNull(processor.processSquare(source, SquareCrop(0.25f, 0.5f, 0.5f)), "orientation $orientation")
            val cornerImage = assertNotNull(BitmapFactory.decodeByteArray(corner.full, 0, corner.full.size))
            // Upright x 100..250, y 150..300: its left part is blue (x < 200), its right part yellow.
            assertTrue(near(Color.BLUE, cornerImage.getPixel(cornerImage.width / 5, cornerImage.height / 2)), "orientation $orientation blue")
            assertTrue(near(Color.YELLOW, cornerImage.getPixel(cornerImage.width * 4 / 5, cornerImage.height / 2)), "orientation $orientation yellow")
            cornerImage.recycle()
        }
    }

    @Test
    fun aCropIsSquareAndAtMost1024() {
        val result = assertNotNull(processor.processSquare(jpeg(3000, 2000), SquareCrop(0.1f, 0f, 1f)))
        assertEquals(result.width, result.height)
        assertEquals(1024, result.width)
        assertEquals(size(result.full), result.width to result.height)
        assertEquals(256, size(result.thumb).first)
    }

    @Test
    fun aSmallCropIsNotEnlarged() {
        val result = assertNotNull(processor.processSquare(jpeg(600, 400), SquareCrop(0f, 0f, 0.5f)))
        assertEquals(200, result.width)
        assertEquals(200, result.height)
    }

    @Test
    fun aCropOutsideThePhotoIsRefused() {
        assertNull(processor.processSquare(jpeg(600, 400), SquareCrop(0.9f, 0f, 1f)))
        assertNull(processor.processSquare(jpeg(600, 400), SquareCrop(0f, 0f, 0f)))
        assertNull(processor.processSquare(jpeg(600, 400), SquareCrop(-0.1f, 0f, 0.5f)))
        assertNull(processor.processSquare(byteArrayOf(1, 2, 3), SquareCrop(0f, 0f, 0.5f)))
    }

    @Test
    fun aCropCarriesNoMetadata() {
        val source = withExif(jpeg(800, 600)) {
            it.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "51/1,30/1,0/1")
            it.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            it.setAttribute(ExifInterface.TAG_MAKE, "Invented")
            it.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
        }

        // A JPEG's metadata block starts with "Exif"; ExifInterface reports defaults even without one.
        fun hasExif(bytes: ByteArray) = "Exif" in String(bytes, Charsets.ISO_8859_1)
        assertTrue(hasExif(source))
        val result = assertNotNull(processor.processSquare(source, SquareCrop(0f, 0f, 1f)))
        for (bytes in listOf(result.full, result.thumb)) {
            assertFalse(hasExif(bytes))
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
            assertNull(exif.getAttribute(ExifInterface.TAG_MAKE))
        }
    }

    @Test
    fun thePreviewIsUpright() {
        val source = quadrantJpeg(400, 300, ExifInterface.ORIENTATION_ROTATE_90)
        val preview = assertNotNull(processor.preview(source))
        assertEquals(400, preview.width)
        assertEquals(300, preview.height)
        assertEquals(400 to 300, size(preview.bytes))
        val decoded = assertNotNull(BitmapFactory.decodeByteArray(preview.bytes, 0, preview.bytes.size))
        assertTrue(near(Color.RED, decoded.getPixel(50, 50)))
        assertTrue(near(Color.YELLOW, decoded.getPixel(350, 250)))
        decoded.recycle()
        assertNull(processor.preview(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun theSampleKeepsUnder24Megapixels() {
        assertEquals(1, BitmapPhotoProcessor.sampleForMemory(4000, 3000))
        assertEquals(2, BitmapPhotoProcessor.sampleForMemory(8000, 6000))
        assertEquals(4, BitmapPhotoProcessor.sampleForMemory(16320, 12240))
        // A crop asks for more detail but never past the memory limit.
        assertEquals(2, BitmapPhotoProcessor.cropSample(4000, 3000, 3000f))
        assertEquals(1, BitmapPhotoProcessor.cropSample(4000, 3000, 1500f))
        assertEquals(4, BitmapPhotoProcessor.cropSample(16320, 12240, 1500f))
        assertEquals(8, BitmapPhotoProcessor.cropSample(16320, 12240, 12240f))
    }
}

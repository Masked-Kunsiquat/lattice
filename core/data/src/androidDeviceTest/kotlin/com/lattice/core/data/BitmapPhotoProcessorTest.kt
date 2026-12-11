package com.lattice.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.lattice.core.data.photos.BitmapPhotoProcessor
import org.junit.After
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        for (x in 0 until 80) for (y in 0 until 40) {
            bitmap.setPixel(
                x, y,
                when {
                    x < 40 && y < 20 -> Color.RED
                    x >= 40 && y < 20 -> Color.GREEN
                    x < 40 -> Color.BLUE
                    else -> Color.YELLOW
                },
            )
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
}

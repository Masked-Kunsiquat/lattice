package com.lattice.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
}

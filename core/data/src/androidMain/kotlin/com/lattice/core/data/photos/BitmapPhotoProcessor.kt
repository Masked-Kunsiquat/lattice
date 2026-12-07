package com.lattice.core.data.photos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decodes with a sample size taken from a bounds-only pass (never the full-size pixels of a huge
 * image), applies the EXIF orientation, shrinks to [FULL_EDGE] and [THUMB_EDGE] and re-encodes as
 * JPEG. `Bitmap.compress` writes no EXIF, which is how GPS and other metadata are stripped.
 */
class BitmapPhotoProcessor : PhotoProcessor {

    override fun process(source: ByteArray): ProcessedPhoto? {
        if (source.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(max(bounds.outWidth, bounds.outHeight), FULL_EDGE)
        }
        val decoded = BitmapFactory.decodeByteArray(source, 0, source.size, options) ?: return null

        var oriented: Bitmap? = null
        var full: Bitmap? = null
        var thumb: Bitmap? = null
        try {
            oriented = orient(decoded, orientation(source))
            full = scaleToEdge(oriented, FULL_EDGE)
            thumb = scaleToEdge(full, THUMB_EDGE)
            return ProcessedPhoto(encode(full), encode(thumb), full.width, full.height)
        } finally {
            // Recycle each distinct bitmap once; the helpers return their input when nothing changes.
            listOfNotNull(decoded, oriented, full, thumb).distinct().forEach { it.recycle() }
        }
    }

    private fun orientation(source: ByteArray): Int = try {
        ExifInterface(ByteArrayInputStream(source))
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (e: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun orient(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /** [bitmap] itself when its longest edge is already within [edge] (never enlarges). */
    private fun scaleToEdge(bitmap: Bitmap, edge: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= edge) return bitmap
        val scale = edge.toFloat() / longest
        val width = max(1, (bitmap.width * scale).roundToInt())
        val height = max(1, (bitmap.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private fun encode(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) { "JPEG encode failed" }
        return out.toByteArray()
    }

    internal companion object {
        const val FULL_EDGE = 2048
        const val THUMB_EDGE = 256
        const val JPEG_QUALITY = 85

        /** The largest power of 2 that keeps the sampled longest edge at or above [target]. */
        fun sampleSize(longestEdge: Int, target: Int): Int {
            var sample = 1
            while (longestEdge / (sample * 2) >= target) sample *= 2
            return sample
        }
    }
}

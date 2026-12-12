package com.lattice.core.data.photos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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

    /**
     * Null refuses the photo (it doesn't decode, or anything else goes wrong). Running out of memory
     * is thrown, not a refusal: callers decide (the photo store reports "can't be added right now").
     */
    override fun process(source: ByteArray): ProcessedPhoto? = try {
        decodeAndEncode(source)
    } catch (e: Exception) {
        null
    }

    private fun decodeAndEncode(source: ByteArray): ProcessedPhoto? {
        if (source.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(max(bounds.outWidth, bounds.outHeight), FULL_EDGE)
        }
        val decoded = BitmapFactory.decodeByteArray(source, 0, source.size, options) ?: return null

        val made = mutableListOf(decoded)
        try {
            // Each step frees its input as soon as it has produced a different output (peak memory).
            fun <T : Bitmap> next(from: Bitmap, to: T): T {
                made += to
                if (to !== from) from.recycle()
                return to
            }
            val flat = next(decoded, flatten(decoded))
            val oriented = next(flat, orient(flat, orientation(source)))
            val full = next(oriented, scaleToEdge(oriented, FULL_EDGE))
            val thumb = scaleToEdge(full, THUMB_EDGE).also { made += it }
            return ProcessedPhoto(encode(full), encode(thumb), full.width, full.height)
        } finally {
            made.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    /** JPEG has no alpha: draw transparent pixels onto white, not black. */
    private fun flatten(bitmap: Bitmap): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        return out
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

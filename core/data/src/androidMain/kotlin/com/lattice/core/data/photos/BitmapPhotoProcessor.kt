package com.lattice.core.data.photos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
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

    /**
     * The upright photo as [process] makes it (the same orientation code, so a [SquareCrop]'s
     * fractions mean the same photo), at most [FULL_EDGE] px, as JPEG bytes.
     */
    override fun preview(source: ByteArray): PhotoPreview? = try {
        decodeAndEncode(source)?.let { PhotoPreview(it.full, it.width, it.height) }
    } catch (e: Exception) {
        null
    }

    /**
     * [crop] of the upright photo as a square of at most [SQUARE_EDGE] px (never enlarged), with
     * its thumbnail. Null refuses the photo (it doesn't decode, or the crop is not inside it).
     * The source is sampled so the crop keeps [SQUARE_EDGE] px where it has them, never decoding
     * more than [MAX_DECODE_PIXELS]; the oriented crop is drawn straight into the target, so no
     * second full-size bitmap is made. Transparency lands on white, as in [process].
     */
    override fun processSquare(source: ByteArray, crop: SquareCrop): ProcessedPhoto? = try {
        cropSquare(source, crop)
    } catch (e: Exception) {
        null
    }

    private fun cropSquare(source: ByteArray, crop: SquareCrop): ProcessedPhoto? {
        if (source.isEmpty()) return null
        if (!(crop.side > 0f && crop.left >= 0f && crop.top >= 0f && crop.side <= 1f && crop.left <= 1f && crop.top <= 1f)) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(source, 0, source.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val orientation = orientation(source)
        val turned = orientation in TURNED
        val uprightWidth = if (turned) bounds.outHeight else bounds.outWidth
        val uprightHeight = if (turned) bounds.outWidth else bounds.outHeight
        val cropSide = crop.side * min(uprightWidth, uprightHeight)
        // The square must lie inside the photo (a pixel of slack for the float fractions).
        if (crop.left * uprightWidth + cropSide > uprightWidth + 1f) return null
        if (crop.top * uprightHeight + cropSide > uprightHeight + 1f) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = cropSample(bounds.outWidth, bounds.outHeight, cropSide)
        }
        val decoded = BitmapFactory.decodeByteArray(source, 0, source.size, options) ?: return null
        var target: Bitmap? = null
        var thumb: Bitmap? = null
        try {
            // Decoded pixels to upright pixels, with the photo's top-left corner at the origin.
            val toUpright = orientationMatrix(orientation) ?: Matrix()
            val box = RectF(0f, 0f, decoded.width.toFloat(), decoded.height.toFloat())
            toUpright.mapRect(box)
            toUpright.postTranslate(-box.left, -box.top)
            val width = box.width()
            val height = box.height()
            val side = min(crop.side * min(width, height), min(width, height))
            val left = (crop.left * width).coerceIn(0f, width - side)
            val top = (crop.top * height).coerceIn(0f, height - side)
            val edge = min(SQUARE_EDGE, side.roundToInt())
            if (edge < 1) return null

            val out = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            target = out
            val canvas = Canvas(out)
            canvas.drawColor(Color.WHITE)
            val draw = Matrix(toUpright)
            draw.postTranslate(-left, -top)
            draw.postScale(edge / side, edge / side)
            canvas.drawBitmap(decoded, draw, Paint(Paint.FILTER_BITMAP_FLAG))
            decoded.recycle()

            val small = scaleToEdge(out, THUMB_EDGE)
            thumb = small
            return ProcessedPhoto(encode(out), encode(small), edge, edge)
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
            target?.recycle()
            if (thumb != null && thumb !== target) thumb.recycle()
        }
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

    /** What turns a decoded bitmap upright, or null when it already is. Shared by [orient] and the crop. */
    private fun orientationMatrix(orientation: Int): Matrix? {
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
            else -> return null
        }
        return matrix
    }

    private fun orient(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = orientationMatrix(orientation) ?: return bitmap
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

        /** The longest edge of a person's photo. */
        const val SQUARE_EDGE = 1024

        /** The most pixels a crop decodes, whatever the source holds. */
        const val MAX_DECODE_PIXELS = 24_000_000L

        /** The orientations that swap the photo's width and height. */
        private val TURNED = setOf(
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE,
            ExifInterface.ORIENTATION_ROTATE_270,
        )

        /** The smallest power of 2 that decodes [width] x [height] in at most [MAX_DECODE_PIXELS]. */
        fun sampleForMemory(width: Int, height: Int): Int {
            var sample = 1
            while (ceil(width / sample.toDouble()) * ceil(height / sample.toDouble()) > MAX_DECODE_PIXELS) sample *= 2
            return sample
        }

        /**
         * The sample for a crop whose side is [cropSide] source pixels: the largest power of 2 that
         * keeps the crop at [SQUARE_EDGE] px or more, but never one that decodes over the memory cap.
         */
        fun cropSample(width: Int, height: Int, cropSide: Float): Int {
            var sample = 1
            while (cropSide / (sample * 2) >= SQUARE_EDGE) sample *= 2
            return max(sample, sampleForMemory(width, height))
        }

        /** The largest power of 2 that keeps the sampled longest edge at or above [target]. */
        fun sampleSize(longestEdge: Int, target: Int): Int {
            var sample = 1
            while (longestEdge / (sample * 2) >= target) sample *= 2
            return sample
        }
    }
}

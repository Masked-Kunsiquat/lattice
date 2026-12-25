package com.lattice.core.data.photos

import kotlinx.serialization.Serializable

/**
 * A square of the upright photo (after its EXIF orientation is applied): [left] and [top] as
 * fractions of its width and height, [side] as a fraction of its shorter edge.
 */
@Serializable
data class SquareCrop(val left: Float, val top: Float, val side: Float)

/**
 * Whether the square lies inside an upright photo of this size. The fractions were chosen on a
 * preview at most [previewEdge] px on its longest side, whose shorter side was rounded to a whole
 * pixel, so an edge may lie up to one preview pixel outside (and always one pixel, for the float
 * fractions). The caller moves such a square back inside.
 */
fun SquareCrop.fitsIn(width: Int, height: Int, previewEdge: Int): Boolean {
    if (!(side > 0f && left >= 0f && top >= 0f && side <= 1f && left <= 1f && top <= 1f)) return false
    val cropSide = side * minOf(width, height)
    val slack = maxOf(1f, maxOf(width, height).toFloat() / previewEdge)
    return left * width + cropSide <= width + slack && top * height + cropSide <= height + slack
}

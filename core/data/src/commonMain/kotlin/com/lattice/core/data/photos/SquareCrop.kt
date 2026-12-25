package com.lattice.core.data.photos

import kotlinx.serialization.Serializable

/**
 * A square of the upright photo (after its EXIF orientation is applied): [left] and [top] as
 * fractions of its width and height, [side] as a fraction of its shorter edge.
 */
@Serializable
data class SquareCrop(val left: Float, val top: Float, val side: Float)

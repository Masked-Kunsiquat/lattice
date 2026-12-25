package com.lattice.core.data.photos

import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem

/**
 * A photo written by [PhotoStore.add]: its file name (no path), the stored pixel size, and
 * [storedBytes], what it took on disk (both files), so a bulk import can bound what it writes.
 */
data class StoredPhoto(val fileName: String, val width: Int, val height: Int, val storedBytes: Long)

/** The upright photo to crop on, as JPEG bytes, at most 2048 px on its longest edge. */
class PhotoPreview(val bytes: ByteArray, val width: Int, val height: Int)

enum class PhotoVariant { FULL, THUMB }

/** Where photo files live. Platform code implements it; the repository only knows file names. */
interface PhotoStore {
    /** Orients, shrinks, strips, encrypts and writes [bytes] as a new unreferenced photo. Refused([InputProblem.PHOTO_CANT_ADD]) for a photo it will never take (too big, or it doesn't decode); any other error, [InputProblem.PHOTO_CANT_ADD_NOW] included, may be transient. */
    suspend fun add(bytes: ByteArray): DataResult<StoredPhoto>

    /** [bytes] turned upright and shrunk to at most 2048 px, for choosing a [SquareCrop] on. Refused as [add] refuses. */
    suspend fun preview(bytes: ByteArray): DataResult<PhotoPreview>

    /**
     * As [add], but keeps only [crop] of the upright photo, at most 1024 px square, with its
     * thumbnail. The fractions mean the same photo [preview] showed.
     */
    suspend fun addSquare(bytes: ByteArray, crop: SquareCrop): DataResult<StoredPhoto>

    /** Plain bytes, or null when the file is missing or cannot be decrypted. */
    suspend fun read(fileName: String, variant: PhotoVariant): ByteArray?

    /**
     * True when either file of the photo is on disk, whether or not it can be decrypted right now
     * (a read can fail for a moment, a Keystore error; that is no reason to forget the photo).
     */
    suspend fun exists(fileName: String): Boolean

    /** Deletes both files of each name; missing files are ignored. */
    suspend fun delete(fileNames: Collection<String>)
}

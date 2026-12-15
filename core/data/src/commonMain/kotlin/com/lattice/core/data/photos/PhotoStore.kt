package com.lattice.core.data.photos

import com.lattice.core.data.util.DataResult

/**
 * A photo written by [PhotoStore.add]: its file name (no path), the stored pixel size, and
 * [storedBytes], what it took on disk (both files), so a bulk import can bound what it writes.
 */
data class StoredPhoto(val fileName: String, val width: Int, val height: Int, val storedBytes: Long)

enum class PhotoVariant { FULL, THUMB }

/** [PhotoStore.add]'s message for a photo it will never take (too big, or it doesn't decode); any other error may be transient. */
const val PHOTO_CANT_ADD = "This photo can't be added."

/** Where photo files live. Platform code implements it; the repository only knows file names. */
interface PhotoStore {
    /** Orients, shrinks, strips, encrypts and writes [bytes] as a new unreferenced photo. InvalidInput("This photo can't be added.") when too big or undecodable. */
    suspend fun add(bytes: ByteArray): DataResult<StoredPhoto>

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

package com.lattice.core.data.testing

import com.lattice.core.data.photos.PhotoPreview
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.data.photos.StoredPhoto
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import java.util.UUID

/** A [PhotoStore] that keeps bytes in a map. [deleted] records every name passed to [delete]. */
class InMemoryPhotoStore : PhotoStore {
    private val files = LinkedHashMap<String, ByteArray>()
    private val deletedNames = mutableListOf<String>()

    /** When true, [add] fails with the same error a real store gives for an unusable photo. */
    var fail: Boolean = false

    /** Runs at the start of [delete] (a test can hold a delete there). */
    var deleteHook: (suspend () -> Unit)? = null

    val deleted: List<String> get() = deletedNames.toList()

    override suspend fun add(bytes: ByteArray): DataResult<StoredPhoto> {
        if (fail) return DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD))
        val name = UUID.randomUUID().toString()
        files[name] = bytes
        return DataResult.Success(StoredPhoto(name, 100, 80, bytes.size.toLong()))
    }

    override suspend fun preview(bytes: ByteArray): DataResult<PhotoPreview> {
        if (fail) return DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD))
        return DataResult.Success(PhotoPreview(bytes, 100, 80))
    }

    override suspend fun addSquare(bytes: ByteArray, crop: SquareCrop): DataResult<StoredPhoto> {
        if (fail) return DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD))
        val name = UUID.randomUUID().toString()
        files[name] = bytes
        return DataResult.Success(StoredPhoto(name, 64, 64, bytes.size.toLong()))
    }

    override suspend fun read(fileName: String, variant: PhotoVariant): ByteArray? = files[fileName]

    override suspend fun exists(fileName: String): Boolean = fileName in files

    override suspend fun delete(fileNames: Collection<String>) {
        deleteHook?.invoke()
        for (name in fileNames) {
            files.remove(name)
            deletedNames += name
        }
    }
}

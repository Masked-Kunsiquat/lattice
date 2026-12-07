package com.lattice.data

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.lattice.features.journal.photos.PhotoPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

/** One byte past the photo store's 50 MB cap: enough for the store to refuse an oversize photo without reading all of it. */
private const val READ_LIMIT = 50L * 1024 * 1024 + 1

/**
 * The system photo picker behind [PhotoPicker]: `PickMultipleVisualMedia`, images only. It needs no
 * storage or media permission. Construct it in the activity's `onCreate` (the launcher must be
 * registered before the activity is started).
 *
 * Like [DocumentIo], the pending callback lives in this object, so a result that arrives after the
 * activity was recreated is dropped and the user just picks again. A picked image is read only when
 * its source is invoked (by the photo store's add), never here.
 */
class PhotoPickerIo(activity: ComponentActivity) {
    // The application's resolver: a source can outlive the activity (the ViewModel runs it).
    private val resolver = activity.applicationContext.contentResolver
    private var onPicked: ((List<suspend () -> ByteArray>) -> Unit)? = null

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        val callback = onPicked
        onPicked = null
        if (uris.isNotEmpty()) callback?.invoke(uris.map { uri -> suspend { read(uri) } })
    }

    val picker = PhotoPicker { callback ->
        onPicked = callback
        launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private suspend fun read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val input = resolver.openInputStream(uri) ?: throw IOException("the photo could not be opened")
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER)
            var total = 0L
            while (total < READ_LIMIT) {
                val n = stream.read(buffer, 0, minOf(buffer.size.toLong(), READ_LIMIT - total).toInt())
                if (n < 0) break
                out.write(buffer, 0, n)
                total += n
            }
            out.toByteArray()
        }
    }

    private companion object {
        const val DEFAULT_BUFFER = 64 * 1024
    }
}

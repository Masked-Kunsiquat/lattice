package com.lattice.data

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.lattice.core.ui.photos.PhotoPicker
import com.lattice.core.ui.photos.PickedPhotoInbox
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One byte past the photo store's 50 MB cap: enough for the store to refuse an oversize photo without reading all of it. */
private const val READ_LIMIT = 50L * 1024 * 1024 + 1

/**
 * The system photo picker behind [PhotoPicker]: `PickMultipleVisualMedia` (and `PickVisualMedia` for one photo), images only. It needs no
 * storage or media permission. Construct it in the activity's `onCreate` (the launcher must be
 * registered before the activity is started).
 *
 * Results go to [inbox], which lives for the process: when the activity is recreated with the
 * picker open, the ActivityResultRegistry hands the result to the new activity's launcher, and the
 * inbox holds it until the screen registers again (no callback is kept here, unlike [DocumentIo]).
 * A picked image is read only when its source is invoked (by the photo store's add), never here.
 */
class PhotoPickerIo(activity: ComponentActivity, private val inbox: PickedPhotoInbox) {
    // The application's resolver, not the activity's: a source can outlive the activity that
    // received it (the ViewModel runs it), and the picker's read grant is the app's.
    private val resolver = activity.applicationContext.contentResolver

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        inbox.deliver(uris.map { uri -> suspend { read(uri) } })
    }

    // One photo, for a person's face (#128): the same inbox, so a result that arrives while the
    // activity is recreated still reaches the page that asked.
    private val oneLauncher = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) inbox.deliver(listOf(suspend { read(uri) }))
    }

    val picker = PhotoPicker(
        launch = { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        launchOne = { oneLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        results = inbox,
    )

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

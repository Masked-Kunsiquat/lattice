package com.lattice.data

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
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
 * Which screen asked is kept in the activity's saved state, so the result finds it even after the
 * process was killed behind the picker.
 * A picked image is read only when its source is invoked (by the photo store's add), never here.
 */
class PhotoPickerIo(activity: ComponentActivity, private val inbox: PickedPhotoInbox) {
    // The application's resolver, not the activity's: a source can outlive the activity that
    // received it (the ViewModel runs it), and the picker's read grant is the app's.
    private val resolver = activity.applicationContext.contentResolver

    /** The screen the open picker belongs to; only one picker is open at a time. */
    private var owner: String? = activity.savedStateRegistry.consumeRestoredStateForKey(STATE)?.getString(STATE_OWNER)

    init {
        activity.savedStateRegistry.registerSavedStateProvider(STATE) { Bundle().apply { putString(STATE_OWNER, owner) } }
    }

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        deliver(uris)
    }

    // One photo, for a person's face (#128): the same inbox, so a result that arrives while the
    // activity is recreated still reaches the page that asked.
    private val oneLauncher = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        deliver(listOfNotNull(uri))
    }

    val picker = PhotoPicker(
        launch = { open(launcher, it) },
        launchOne = { open(oneLauncher, it) },
        results = inbox,
    )

    private fun open(launcher: ActivityResultLauncher<PickVisualMediaRequest>, owner: String) {
        this.owner = owner
        launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun deliver(uris: List<Uri>) {
        owner?.let { inbox.deliver(it, uris.map { uri -> suspend { read(uri) } }) }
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
        const val STATE = "photo-picker"
        const val STATE_OWNER = "owner"
    }
}

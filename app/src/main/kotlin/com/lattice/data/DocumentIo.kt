package com.lattice.data

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.lattice.features.settings.DocumentActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** The largest file an import reads (a guard against picking something huge by mistake). */
private const val MAX_IMPORT_BYTES = 64L * 1024 * 1024

private const val JSON_MIME = "application/json"

/**
 * The Storage Access Framework pickers behind [DocumentActions]: `CreateDocument` for export and
 * `OpenDocument` for import. Construct it in the activity's `onCreate` (launchers must be
 * registered before the activity is started).
 *
 * The pending callback lives in this object, so a picker result that arrives after the activity
 * was recreated (rotation, or process death while the picker was open) is dropped: the user just
 * picks again. Nothing is written or read without a fresh pick.
 */
class DocumentIo(activity: ComponentActivity) {
    // The application's resolver: the write/read lambdas can outlive the activity (the ViewModel
    // runs them), and must not keep it alive.
    private val resolver = activity.applicationContext.contentResolver
    private var onCreated: ((Uri) -> Unit)? = null
    private var onOpened: ((Uri) -> Unit)? = null
    private var onFolder: ((Uri) -> Unit)? = null

    private val createLauncher: ActivityResultLauncher<String> =
        activity.registerForActivityResult(ActivityResultContracts.CreateDocument(JSON_MIME)) { uri ->
            val callback = onCreated
            onCreated = null
            if (uri != null) callback?.invoke(uri)
        }

    private val openLauncher: ActivityResultLauncher<Array<String>> =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val callback = onOpened
            onOpened = null
            if (uri != null) callback?.invoke(uri)
        }

    private val folderLauncher: ActivityResultLauncher<Uri?> =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            val callback = onFolder
            onFolder = null
            if (uri != null) callback?.invoke(uri)
        }

    val actions = DocumentActions(
        createDocument = { suggestedName, onPicked ->
            onCreated = { uri -> onPicked { bytes -> write(uri, bytes) } }
            createLauncher.launch(suggestedName)
        },
        openDocument = { onPicked ->
            onOpened = { uri -> onPicked { read(uri) } }
            // Some providers label JSON as text/plain or octet-stream; the codec decides what is valid.
            openLauncher.launch(arrayOf(JSON_MIME, "text/plain", "application/octet-stream"))
        },
        // The persistable permission is taken by BackupFolderStore.setFolder, not here.
        pickFolder = { onPicked ->
            onFolder = { uri -> onPicked(uri.toString()) }
            folderLauncher.launch(null)
        },
    )

    /** Writes [bytes] to [uri] through the content resolver, truncating whatever was there. */
    private suspend fun write(uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
        // "wt" truncates; a provider that rejects it gets "w" (CreateDocument made the file empty).
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: IllegalArgumentException) {
            resolver.openOutputStream(uri, "w")
        } catch (e: java.io.FileNotFoundException) {
            resolver.openOutputStream(uri, "w")
        } ?: throw IOException("the file could not be opened for writing")
        stream.use { it.write(bytes); it.flush() }
    }

    /** Reads all of [uri] through the content resolver, refusing files over [MAX_IMPORT_BYTES]. */
    private suspend fun read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val stream = resolver.openInputStream(uri)
            ?: throw IOException("the file could not be opened")
        stream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > MAX_IMPORT_BYTES) throw IOException("the file is larger than 64 MB")
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    }
}

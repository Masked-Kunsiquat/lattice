package com.lattice.data

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.features.settings.DocumentActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException

private const val ZIP_MIME = "application/zip"

/**
 * The Storage Access Framework pickers behind [DocumentActions]: `CreateDocument` for export,
 * `OpenDocument` for import, `OpenDocumentTree` for the backup folder and for saving the Daylio
 * import's other attachments. Construct it in the activity's `onCreate` (launchers must be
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
        activity.registerForActivityResult(ActivityResultContracts.CreateDocument(ZIP_MIME)) { uri ->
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
            onCreated = { uri -> onPicked { block -> write(uri, block) } }
            createLauncher.launch(suggestedName)
        },
        openDocument = { onPicked ->
            onOpened = { uri -> onPicked { block -> read(uri, block) } }
            // A zip export. Some providers label it octet-stream; the importer checks the content.
            openLauncher.launch(arrayOf(ZIP_MIME, "application/octet-stream"))
        },
        // The persistable permission is taken by BackupFolderStore.setFolder, not here.
        pickFolder = { onPicked ->
            onFolder = { uri -> onPicked(uri.toString()) }
            folderLauncher.launch(null)
        },
        // The Daylio import's other attachments: one-off writes, so no persistable permission.
        createInFolder = { onPicked ->
            onFolder = { tree -> onPicked { name, mime, block -> createIn(tree, name, mime, block) } }
            folderLauncher.launch(null)
        },
    )

    /** Creates [name] in the picked folder [tree] (the provider may adjust the name on a clash) and writes it. */
    private suspend fun createIn(tree: Uri, name: String, mime: String, block: suspend (BackupSink) -> Unit) =
        withContext(Dispatchers.IO) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val uri = DocumentsContract.createDocument(resolver, parent, mime, name)
                ?: throw IOException("the file could not be created")
            // From here the document exists: any failure, a cancellation included (write's own
            // dispatcher switch can throw before its try), deletes it rather than leaving it empty.
            try {
                write(uri, block)
            } catch (e: Throwable) {
                withContext(NonCancellable) { runCatching { DocumentsContract.deleteDocument(resolver, uri) } }
                throw e
            }
        }

    /** Runs [block] against a sink that writes to [uri] through the content resolver, truncating whatever was there. */
    private suspend fun write(uri: Uri, block: suspend (BackupSink) -> Unit) = withContext(Dispatchers.IO) {
        try {
            writeTo(uri, block)
        } catch (e: Throwable) {
            // A failed export must not leave a half-written file ("Nothing was written."). Best effort.
            withContext(NonCancellable) { runCatching { DocumentsContract.deleteDocument(resolver, uri) } }
            throw e
        }
    }

    private suspend fun writeTo(uri: Uri, block: suspend (BackupSink) -> Unit) {
        // "wt" truncates; a provider that rejects it gets "w" (CreateDocument made the file empty).
        val stream = try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: IllegalArgumentException) {
            resolver.openOutputStream(uri, "w")
        } catch (e: java.io.FileNotFoundException) {
            resolver.openOutputStream(uri, "w")
        } ?: throw IOException("the file could not be opened for writing")
        stream.use { out ->
            block(BackupSink { bytes, offset, length -> out.write(bytes, offset, length) })
            out.flush()
        }
    }

    /** Runs [block] against a source that reads [uri] through the content resolver. The importer enforces the size caps. */
    private suspend fun read(uri: Uri, block: suspend (BackupSource) -> Unit) = withContext(Dispatchers.IO) {
        val stream = resolver.openInputStream(uri)
            ?: throw IOException("the file could not be opened")
        stream.use { input -> block(BackupSource { buffer -> input.read(buffer) }) }
    }
}

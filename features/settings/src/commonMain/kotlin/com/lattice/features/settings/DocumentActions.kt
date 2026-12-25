package com.lattice.features.settings

import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.daylio.CreateFile

/**
 * Platform file pickers for export and import, supplied from the platform entry point (Android:
 * `DocumentIo` in the app module, backed by the Storage Access Framework). Each picker calls its
 * callback only when the user picked a file; a cancelled picker calls nothing.
 *
 * - [createDocument] asks where to save a new file named `suggestedName` and hands back a writer
 *   for it: call it with a block that receives the file's [BackupSink] (streamed, never a whole ByteArray).
 * - [openDocument] asks for a file to open and hands back a reader for it: call it with a block
 *   that receives the file's [BackupSource].
 *
 * - [pickFolder] asks for a folder (the automatic backup's destination) and hands back its tree URI.
 * - [createInFolder] asks for a folder and hands back a [CreateFile] that writes new files into it
 *   (the Daylio import's other attachments), with an id that is the same for the same folder.
 *   Where there is none, it does nothing.
 * - [share] writes a file for another app and asks which; null where files can't be shared.
 *
 * The writer and reader open the file, run the block and close the file; the sink and source do
their I/O off the main thread (the block is expected to run on an IO dispatcher too).
 */
class DocumentActions(
    val createDocument: (suggestedName: String, onPicked: (write: suspend (suspend (BackupSink) -> Unit) -> Unit) -> Unit) -> Unit,
    val openDocument: (onPicked: (read: suspend (suspend (BackupSource) -> Unit) -> Unit) -> Unit) -> Unit,
    val pickFolder: (onPicked: (treeUri: String) -> Unit) -> Unit = {},
    val createInFolder: (onPicked: (folder: String, create: CreateFile) -> Unit) -> Unit = {},
    val share: ShareFile? = null,
)

/** Runs `write` into a new file called `name`, then asks which app to send it to. Throws if it could not be written. */
typealias ShareFile = suspend (name: String, write: suspend (BackupSink) -> Unit) -> Unit

package com.lattice.features.settings

/**
 * Platform file pickers for export and import, supplied from the platform entry point (Android:
 * `DocumentIo` in the app module, backed by the Storage Access Framework). Each picker calls its
 * callback only when the user picked a file; a cancelled picker calls nothing.
 *
 * - [createDocument] asks where to save a new file named `suggestedName` and hands back a writer
 *   for it.
 * - [openDocument] asks for a file to open and hands back a reader for it.
 *
 * - [pickFolder] asks for a folder (the automatic backup's destination) and hands back its tree URI.
 *
 * The writer and reader do their I/O off the main thread.
 */
class DocumentActions(
    val createDocument: (suggestedName: String, onPicked: (write: suspend (ByteArray) -> Unit) -> Unit) -> Unit,
    val openDocument: (onPicked: (read: suspend () -> ByteArray) -> Unit) -> Unit,
    val pickFolder: (onPicked: (treeUri: String) -> Unit) -> Unit = {},
)

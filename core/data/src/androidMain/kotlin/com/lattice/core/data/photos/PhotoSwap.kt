package com.lattice.core.data.photos

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Moves an import's staged photo folder into place, and finishes or undoes a move that a crash
 * interrupted. Folders under [root] (the app's files folder):
 * - `photos/`: the live photos;
 * - `photos-import-<millis>/`: a staging folder, laid out like `photos/`;
 * - `photos-old/`: the live photos while the staging folder moves into place;
 * - `photos-swap`: the marker, holding the staging folder's name. It exists from just before
 *   the rows are replaced until the swap is done.
 * - `<name>.discard/`: a folder being deleted. It is renamed first, so a half-deleted folder
 *   never looks like a staging folder or like `photos-old`.
 *
 * [rowNames] are the `entry_photos` file names in the database. Nothing here logs a file name.
 * Every step checks its result and throws [IOException] when a rename or delete fails.
 */
class PhotoSwap(private val root: File, private val rowNames: suspend () -> Set<String>) {
    private val photos = File(root, PHOTOS)
    private val old = File(root, OLD)
    private val marker = File(root, MARKER)

    /** Records, durably, that the import staged in [stagingName] is about to replace the rows. */
    fun writeMarker(stagingName: String) {
        require(isStagingName(stagingName)) { "Not a staging folder name" }
        val tmp = File(root, "$MARKER.tmp")
        try {
            FileOutputStream(tmp).use {
                it.write(stagingName.encodeToByteArray())
                it.fd.sync()
            }
            if (!tmp.renameTo(marker)) {
                // Windows hosts cannot rename over an existing file; Android can.
                if (!marker.delete() || !tmp.renameTo(marker)) throw IOException("Could not write the swap marker")
            }
        } finally {
            tmp.delete()
        }
    }

    fun clearMarker() {
        if (!marker.delete() && marker.exists()) throw IOException("Could not remove the swap marker")
    }

    /** Moves `photos/` to `photos-old/`, [staging] to `photos/`, then deletes `photos-old/`. */
    fun swap(staging: File) {
        if (photos.exists()) {
            discard(old) // only a stale leftover can be here: the live photos are still in photos/
            rename(photos, old)
        }
        rename(staging, photos)
        discard(old)
    }

    /**
     * At start-up, before any sweep: finishes or undoes an interrupted import ([resolveMarker]),
     * then deletes staging folders no import is using any more (a crash while staging leaves
     * one). Safe to run again after a crash at any point, including inside itself.
     */
    suspend fun recover() {
        resolveMarker()
        discardLeftovers()
    }

    /**
     * If the marker exists, finishes the swap (the rows name exactly the staged photos) or undoes
     * it (they do not), then removes the marker. Without a marker it does nothing. Idempotent.
     */
    suspend fun resolveMarker() {
        if (!marker.exists()) return
        val staging = readMarker()?.let { File(root, it) }
        if (staging != null && staging.isDirectory) {
            if (rowNames() == stagedNames(staging)) {
                // The rows were replaced: finish the swap.
                if (photos.exists()) {
                    discard(old)
                    rename(photos, old)
                }
                rename(staging, photos)
                discard(old)
            } else {
                // The rows were not replaced: undo. photos/ comes back before staging goes.
                if (!photos.exists() && old.exists()) rename(old, photos)
                discard(staging)
            }
        } else {
            // The staging folder is gone, so the swap finished (or the undo had already removed
            // it). photos/ is only missing if an undo stopped before putting photos-old back.
            if (!photos.exists() && old.exists()) rename(old, photos) else discard(old)
        }
        clearMarker()
    }

    /** The photo names in [staging]: the base names of its `.img` and `.thumb` files. */
    private fun stagedNames(staging: File): Set<String> =
        staging.list().orEmpty()
            .filter { it.endsWith(".img") || it.endsWith(".thumb") }
            .map { it.substringBefore('.') }
            .toSet()

    private fun readMarker(): String? =
        try {
            marker.readText().trim().takeIf { isStagingName(it) }
        } catch (e: IOException) {
            null
        }

    /** Deletes staging folders no marker names and half-deleted `.discard` folders. */
    private fun discardLeftovers() {
        for (dir in root.listFiles().orEmpty()) {
            if (!dir.isDirectory) continue
            when {
                dir.name.endsWith(DISCARD) -> if (!dir.deleteRecursively()) throw IOException("Could not delete a folder")
                isStagingName(dir.name) -> discard(dir)
            }
        }
    }

    private fun rename(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("Could not move a photo folder")
    }

    companion object {
        const val PHOTOS = "photos"
        const val OLD = "photos-old"
        const val MARKER = "photos-swap"
        const val STAGING_PREFIX = "photos-import-"
        private const val DISCARD = ".discard"
        private val STAGING_NAME = Regex("photos-import-[0-9]+(-[0-9]+)?")

        fun isStagingName(name: String) = STAGING_NAME.matches(name)

        /** Renames [dir] to `<name>.discard`, then deletes it. A missing [dir] is fine. */
        fun discard(dir: File) {
            if (!dir.exists()) return
            val target = File(dir.parentFile, dir.name + DISCARD)
            if (target.exists() && !target.deleteRecursively()) throw IOException("Could not delete a folder")
            if (!dir.renameTo(target)) throw IOException("Could not delete a folder")
            if (!target.deleteRecursively()) throw IOException("Could not delete a folder")
        }
    }
}

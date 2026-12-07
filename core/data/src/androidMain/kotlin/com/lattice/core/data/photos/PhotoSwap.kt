package com.lattice.core.data.photos

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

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
 * Every step checks its result and throws [IOException] when a rename or delete fails. [root] is
 * fsynced after the marker is written and after the folder moves, so a power cut cannot keep
 * the database's commit but lose a rename it depends on.
 */
class PhotoSwap internal constructor(
    private val root: File,
    private val rowNames: suspend () -> Set<String>,
    private val move: (File, File) -> Boolean,
) {
    constructor(root: File, rowNames: suspend () -> Set<String>) : this(root, rowNames, { from, to -> from.renameTo(to) })

    private val photos = File(root, PHOTOS)
    private val old = File(root, OLD)
    private val marker = File(root, MARKER)

    /** What [resolveMarker] did. */
    enum class Resolution {
        /** There was no marker. */
        NONE,

        /** The rows named the staged photos: they are now in `photos/`. */
        FINISHED,

        /** The rows did not: the staging folder is gone and `photos/` is the old one. */
        UNDONE,
    }

    fun hasMarker(): Boolean = marker.exists()

    /** The staging folder the marker names, or null without a (valid) marker. */
    fun markedStagingName(): String? = if (marker.exists()) readMarker() else null

    /**
     * Writes the `committing` sentinel into [staging], durably. A commit does it just before
     * [writeMarker]; preparing never does. Only a folder with it may be adopted without a marker.
     */
    fun markCommitting(staging: File) {
        FileOutputStream(File(staging, COMMITTING)).use { it.fd.sync() }
        syncDir(staging)
        syncRoot()
    }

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
            syncRoot()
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
        syncRoot()
        File(photos, COMMITTING).delete() // the sentinel's job ends here; a leftover one is harmless
        discard(old)
    }

    /**
     * At start-up, before any sweep and before any import can start: finishes or undoes an
     * interrupted import ([resolveMarker]), then tidies what no marker covers. A `photos-old`
     * goes back to `photos/` if that is missing and is deleted otherwise. A staging folder that a
     * commit marked (`committing`), that is complete (every `.img` has its `.thumb`) and whose
     * non-empty photo names are exactly the rows' is swapped in: the rows were committed but the
     * marker was lost. Any other staging folder is deleted (a crash while staging leaves
     * one). Safe to run again after a crash at any point, including inside itself.
     */
    suspend fun recover() {
        resolveMarker()
        if (old.exists()) {
            if (!photos.exists()) {
                rename(old, photos)
                syncRoot()
            } else {
                discard(old)
            }
        }
        discardLeftovers()
    }

    /**
     * If the marker exists, finishes the swap (the rows name exactly the staged photos) or undoes
     * it (they do not), then removes the marker. Without a marker it does nothing. Idempotent.
     */
    suspend fun resolveMarker(): Resolution {
        if (!marker.exists()) return Resolution.NONE
        val staging = readMarker()?.let { File(root, it) }
        val resolution: Resolution
        if (staging != null && staging.isDirectory) {
            if (rowNames() == stagedNames(staging)) {
                // The rows were replaced: finish the swap.
                swap(staging)
                resolution = Resolution.FINISHED
            } else {
                // The rows were not replaced: undo. photos/ comes back before staging goes.
                if (!photos.exists() && old.exists()) {
                    rename(old, photos)
                    syncRoot()
                }
                discard(staging)
                resolution = Resolution.UNDONE
            }
        } else {
            // The staging folder is gone, so the swap finished (or an undo had already removed
            // it). photos/ is only missing if an undo stopped before putting photos-old back.
            if (!photos.exists() && old.exists()) {
                rename(old, photos)
                syncRoot()
                resolution = Resolution.UNDONE
            } else {
                discard(old)
                resolution = Resolution.FINISHED
            }
        }
        clearMarker()
        return resolution
    }

    /** The photo names in [staging]: the base names of its `.img` and `.thumb` files. */
    fun stagedNames(staging: File): Set<String> =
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

    /** Adopts or deletes staging folders no marker names; deletes half-deleted `.discard` folders. */
    private suspend fun discardLeftovers() {
        var rows: Set<String>? = null
        for (dir in root.listFiles().orEmpty().sortedBy { it.name }) {
            if (!dir.isDirectory) continue
            when {
                dir.name.endsWith(DISCARD) -> if (!dir.deleteRecursively()) throw IOException("Could not delete a folder")
                isStagingName(dir.name) -> {
                    // Adopt only what a commit marked and wrote completely, and the rows name.
                    val names = stagedNames(dir)
                    val adoptable = File(dir, COMMITTING).isFile && isComplete(dir) && names.isNotEmpty() &&
                        names == (rows ?: rowNames().also { rows = it })
                    if (adoptable) swap(dir) else discard(dir)
                }
            }
        }
    }

    /** Every photo in [staging] has both its `.img` and its `.thumb`. */
    private fun isComplete(staging: File): Boolean {
        val list = staging.list().orEmpty()
        val full = list.filter { it.endsWith(".img") }.map { it.removeSuffix(".img") }.toSet()
        val thumb = list.filter { it.endsWith(".thumb") }.map { it.removeSuffix(".thumb") }.toSet()
        return full == thumb
    }

    private fun rename(from: File, to: File) {
        if (!move(from, to)) throw IOException("Could not move a photo folder")
    }

    /** Makes the renames in [root] durable. Hosts that cannot fsync a folder (Windows) skip it. */
    private fun syncRoot() = syncDir(root)

    private fun syncDir(dir: File) {
        try {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (_: Exception) {
            // best effort: not every file system lets a folder be opened or forced
        }
    }

    companion object {
        const val PHOTOS = "photos"
        const val OLD = "photos-old"
        const val MARKER = "photos-swap"
        const val STAGING_PREFIX = "photos-import-"
        private const val DISCARD = ".discard"
        private const val COMMITTING = "committing"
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

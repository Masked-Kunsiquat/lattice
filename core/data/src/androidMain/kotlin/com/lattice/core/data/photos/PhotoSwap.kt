package com.lattice.core.data.photos

import com.lattice.core.data.time.AppClock
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
 * [rowNames] are the photo file names in the database (`entry_photos` and `person_photos`). An import stages every image
 * under a fresh random name, so a staged name can only be in the rows if that import's
 * transaction committed: **committed if and only if the rows hold at least one staged name**.
 * Rows added later (a photo saved while a swap was pending) do not hide that. An empty staging
 * folder proves nothing, so it is never installed by recovery; the old files it would have
 * replaced are then orphans that [PhotoFiles.sweep] removes. Nothing here logs a file name.
 * Every step checks its result and throws [IOException] when a rename or delete fails. [root] is
 * fsynced after the marker is written and after the folder moves, so a power cut cannot keep
 * the database's commit but lose a rename it depends on.
 *
 * Only [swap] holds [PhotoFolderLock]. [recover] and the undo paths of [resolveMarker] move
 * folders without it: they run before start-up readiness lets [AndroidPhotoStore.add] in, or
 * while the marker or `photos-old/` makes its check under the lock refuse.
 */
class PhotoSwap internal constructor(
    private val root: File,
    private val clock: AppClock,
    private val rowNames: suspend () -> Set<String>,
    private val move: (File, File) -> Boolean,
) {
    constructor(root: File, clock: AppClock, rowNames: suspend () -> Set<String>) :
        this(root, clock, rowNames, { from, to -> from.renameTo(to) })

    private val photos = File(root, PHOTOS)
    private val old = File(root, OLD)
    private val marker = File(root, MARKER)

    /** What [resolveMarker] did. */
    enum class Resolution {
        /** There was no marker. */
        NONE,

        /** The rows held a staged name: the staged photos are now in `photos/`. */
        FINISHED,

        /** They did not (or nothing was staged): the staging folder is gone and `photos/` is the old one. */
        UNDONE,
    }

    fun hasMarker(): Boolean = marker.exists()

    /**
     * True while an import's swap is unresolved: the marker exists, a staging folder carries the
     * `committing` sentinel (a commit is under way, or a committed folder whose marker was lost
     * could not be adopted), or `photos-old/` exists (outside a commit, only when recovery could
     * not move it back or sort it: it may hold photos the rows name). Work that reads or writes
     * `photos/` waits while it is true. A `photos-old.discard/` does not count: [discard] renames
     * a folder only after [keepRowFiles] moved out everything still needed.
     */
    fun hasPendingSwap(): Boolean =
        marker.exists() || old.exists() ||
            root.listFiles().orEmpty().any { it.isDirectory && isStagingName(it.name) && File(it, COMMITTING).isFile }

    /** Whether [staging] carries the `committing` sentinel: a commit has started with it. */
    fun isCommitting(staging: File): Boolean = File(staging, COMMITTING).isFile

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

    /**
     * Moves `photos/` to `photos-old/`, [staging] to `photos/`, moves back any file of
     * `photos-old/` the rows still hold ([keepRowFiles]), then deletes `photos-old/`. Holds
     * [PhotoFolderLock] throughout, so [AndroidPhotoStore.add] never writes into a folder that is
     * being moved, nor recreates `photos/` between the two renames.
     */
    suspend fun swap(staging: File) = PhotoFolderLock.mutex.withLock {
        if (photos.exists()) {
            // A photos-old here is an earlier attempt's (a retry from [resolveMarker] after
            // installing the staging failed): keep what it still needs before deleting it.
            keepRowFiles()
            discard(old)
            rename(photos, old)
        }
        rename(staging, photos)
        syncRoot()
        File(photos, COMMITTING).delete() // the sentinel's job ends here; a leftover one is harmless
        keepRowFiles()
        discard(old)
    }

    /**
     * Before `photos-old/` is deleted at the end of a finished swap: moves into `photos/` every
     * `.img`/`.thumb` of `photos-old/` that `photos/` lacks, deciding per photo (base name), never
     * per file. A photo is kept when the rows hold it (a photo saved while the swap was pending),
     * when any of its files was written within [PhotoFiles.SWEEP_GRACE_MS] by [clock] (a photo
     * added in an editor and not saved yet; if it is never saved, the sweep removes it later), or
     * when one of its files is already in `photos/` (an earlier, interrupted pass moved it: its
     * sibling follows, whatever the sibling's own time). Staged names are fresh, so a name in both
     * folders can only have come from `photos-old/`. Renames only, before anything is deleted, so
     * a crash here leaves the rest in `photos-old/` for the next run. The rows are read only when
     * an older photo needs them; if they cannot be read this throws and `photos-old/` is kept.
     */
    private suspend fun keepRowFiles() {
        if (!old.isDirectory || !photos.isDirectory) return
        val installed = photos.list().orEmpty().toHashSet()
        val candidates = old.listFiles().orEmpty()
            .filter { it.isFile && (it.name.endsWith(".img") || it.name.endsWith(".thumb")) && it.name !in installed }
        if (candidates.isEmpty()) return
        val cutoff = clock.now().toEpochMilliseconds() - PhotoFiles.SWEEP_GRACE_MS
        val installedBases = installed.mapTo(HashSet()) { it.substringBefore('.') }
        val recent = candidates.filter { it.lastModified() >= cutoff }.mapTo(HashSet()) { it.name.substringBefore('.') }
        var held: Set<String>? = null
        var moved = false
        for (file in candidates) {
            val base = file.name.substringBefore('.')
            val keep = base in recent || base in installedBases || base in (held ?: rowNames().also { held = it })
            if (!keep) continue
            rename(file, File(photos, file.name))
            moved = true
        }
        if (moved) syncRoot()
    }

    /**
     * At start-up, before any sweep and before any import can start: finishes or undoes an
     * interrupted import ([resolveMarker]), then tidies what no marker covers. A `photos-old`
     * goes back to `photos/` if that is missing and is deleted otherwise. A staging folder that a
     * commit marked (`committing`), that is complete (every `.img` has its `.thumb`) and that
     * holds a name the rows hold ([isCommitted]) is swapped in: the rows were committed but the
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
                keepRowFiles()
                discard(old)
            }
        }
        discardLeftovers()
    }

    /**
     * If the marker exists, finishes the swap (the import committed: [isCommitted]) or undoes it
     * (it did not, or its staging folder is empty), then removes the marker. Without a marker it
     * does nothing. Idempotent.
     */
    suspend fun resolveMarker(): Resolution {
        if (!marker.exists()) return Resolution.NONE
        val staging = readMarker()?.let { File(root, it) }
        val resolution: Resolution
        if (staging != null && staging.isDirectory) {
            val staged = stagedNames(staging)
            if (staged.isNotEmpty() && isCommitted(staged, rowNames())) {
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
                keepRowFiles()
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
                        isCommitted(names, rows ?: rowNames().also { rows = it })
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

        /**
         * Whether an import whose staging folder holds [staged] committed, given the rows' names:
         * its names are fresh, so any of them in the rows proves it. An empty set proves nothing.
         */
        fun isCommitted(staged: Set<String>, rows: Set<String>): Boolean = staged.any { it in rows }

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

/**
 * One per process: held by [PhotoSwap.swap] while it moves the photo folders, and by
 * [AndroidPhotoStore.add] while it checks for a pending swap and writes a new photo's files.
 */
internal object PhotoFolderLock {
    val mutex = Mutex()
}

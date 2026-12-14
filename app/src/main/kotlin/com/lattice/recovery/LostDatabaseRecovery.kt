package com.lattice.recovery

import com.lattice.core.data.photos.PhotoSwap
import java.io.File
import java.io.IOException

/**
 * The database file's sidecars, in the order they are moved: the database itself LAST. If the
 * process dies part-way, `lattice.db` is still in place, so the next start shows the recovery
 * screen again instead of creating a fresh database beside the old WAL (which SQLite could then
 * discard, losing the old journal's last commits). The raw-key migration's files
 * (`RawKeyMigration`: its copies and the `.unopenable` file it sets aside) go before it too: a copy
 * left beside a fresh database could otherwise be put back over it.
 */
private val DATABASE_SUFFIXES = listOf("-journal", "-shm", "-wal", ".pre-rawkey.tmp", ".pre-rawkey", ".unopenable", "")

/** The wrapped key file and its half-written sibling. */
private val KEY_SUFFIXES = listOf("", ".tmp")

/**
 * An import's photo folders beside `photos/` (see [PhotoSwap]): staging folders, `photos-old`, and
 * folders being deleted (`<name>.discard`). An earlier recovery's `.lost-` archives are not.
 */
internal fun isPhotoImportFolder(name: String): Boolean {
    if (name.contains(".lost-")) return false
    val base = name.removeSuffix(".discard")
    return base == PhotoSwap.OLD || PhotoSwap.isStagingName(base) || (name.endsWith(".discard") && base == PhotoSwap.PHOTOS)
}

/**
 * The file side of "Start fresh" when the database cannot be opened (see [KeyLostScreen]).
 *
 * The encrypted database and its sidecars are renamed to `<name>.lost-<epochMillis>`, never
 * deleted, and then so is the wrapped key (`db.key`, `db.key.tmp`). If the Keystore was only
 * briefly failing, the old journal can still be decrypted from those files with the same Keystore
 * key, so [dropUnusableWrappingKey] is expected to delete that key only if it can no longer be
 * used. The next start then creates a new passphrase and an empty database.
 *
 * The caller must close the database first and restart the process afterwards.
 */
class LostDatabaseRecovery(
    private val dropUnusableWrappingKey: () -> Unit,
    private val rename: (from: File, to: File) -> Boolean = { from, to -> from.renameTo(to) },
) {

    /**
     * Moves the `photos/` directory aside, then every import leftover beside it
     * ([isPhotoImportFolder], then the `photos-swap` marker), then `photo.key`, then the database
     * files, then the key files. Returns the renamed files.
     *
     * @throws IOException if a file cannot be moved; files moved so far stay moved, the database
     * (moved last) and the key are kept, so trying again picks up where this stopped.
     */
    fun startFresh(dbFile: File, keyFile: File, nowMillis: Long, photoDir: File, photoKeyFile: File): List<File> {
        // Photos first, the database files (lattice.db last) after: if anything is interrupted,
        // lattice.db is still in place, so the next start shows the recovery screen again and the
        // retry continues. Moving the database first could let a fresh empty database and the
        // photo sweep delete photos that are still readable.
        // The import leftovers hold photos too (a staged import, the photos a swap set aside):
        // they are moved, never deleted, and before the marker, so if this stops part-way the
        // marker still describes them to start-up recovery.
        val files = photoDir.parentFile
        val leftovers = files?.listFiles().orEmpty()
            .filter { it.isDirectory && isPhotoImportFolder(it.name) }
            .sortedBy { it.name }
        val moved = moveAside(photoDir, listOf(""), nowMillis) +
            leftovers.flatMap { moveAside(it, listOf(""), nowMillis) } +
            (files?.let { moveAside(File(it, PhotoSwap.MARKER), KEY_SUFFIXES, nowMillis) } ?: emptyList()) +
            moveAside(photoKeyFile, KEY_SUFFIXES, nowMillis) +
            moveAside(dbFile, DATABASE_SUFFIXES, nowMillis) +
            moveAside(keyFile, KEY_SUFFIXES, nowMillis)
        dropUnusableWrappingKey()
        return moved
    }

    private fun moveAside(base: File, suffixes: List<String>, nowMillis: Long): List<File> =
        suffixes.mapNotNull { suffix ->
            val file = File(base.path + suffix)
            if (!file.exists()) return@mapNotNull null
            val target = lostName(file, nowMillis)
            if (!rename(file, target)) throw IOException("could not move ${file.name} aside")
            target
        }

    /** `<name>.lost-<millis>`, with a counter if that name is somehow taken: never overwrite. */
    private fun lostName(file: File, nowMillis: Long): File {
        var candidate = File(file.parentFile, "${file.name}.lost-$nowMillis")
        var n = 1
        while (candidate.exists()) {
            candidate = File(file.parentFile, "${file.name}.lost-$nowMillis-$n")
            n++
        }
        return candidate
    }
}

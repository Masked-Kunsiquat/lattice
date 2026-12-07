package com.lattice.recovery

import java.io.File
import java.io.IOException

/**
 * The database file's sidecars, in the order they are moved: the database itself LAST. If the
 * process dies part-way, `lattice.db` is still in place, so the next start shows the recovery
 * screen again instead of creating a fresh database beside the old WAL (which SQLite could then
 * discard, losing the old journal's last commits).
 */
private val DATABASE_SUFFIXES = listOf("-journal", "-shm", "-wal", "")

/** The wrapped key file and its half-written sibling. */
private val KEY_SUFFIXES = listOf("", ".tmp")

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
     * Moves the database files aside, then the key files, then the `photos/` directory and `photo.key`. Returns the renamed files.
     *
     * @throws IOException if a file cannot be moved; files moved so far stay moved, the database
     * (moved last) and the key are kept, so trying again picks up where this stopped.
     */
    fun startFresh(dbFile: File, keyFile: File, nowMillis: Long, photoDir: File, photoKeyFile: File): List<File> {
        // Photos go after the database and db.key, so an interruption still shows the recovery screen.
        val moved = moveAside(dbFile, DATABASE_SUFFIXES, nowMillis) +
            moveAside(keyFile, KEY_SUFFIXES, nowMillis) +
            moveAside(photoDir, listOf(""), nowMillis) +
            moveAside(photoKeyFile, KEY_SUFFIXES, nowMillis)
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

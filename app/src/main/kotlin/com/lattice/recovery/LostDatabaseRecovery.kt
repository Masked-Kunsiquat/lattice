package com.lattice.recovery

import java.io.File
import java.io.IOException

/** The database file's sidecars, in the order they are moved (the database itself first). */
private val DATABASE_SUFFIXES = listOf("", "-wal", "-shm", "-journal")

/**
 * The file side of "Start fresh" after the database key is lost (see [KeyLostScreen]).
 *
 * The encrypted database and its sidecars are renamed to `<name>.lost-<epochMillis>`, never
 * deleted: they cannot be opened on this device, but they are the user's data. Only then is the
 * wrapped key (`db.key`, `db.key.tmp`) deleted and [deleteWrappingKey] called, so the next start
 * creates a new key and an empty database.
 *
 * The caller must close the database first and restart the process afterwards.
 */
class LostDatabaseRecovery(private val deleteWrappingKey: () -> Unit) {

    /**
     * Moves the database files aside and drops the key. Returns the renamed files.
     *
     * @throws IOException if a file cannot be moved or the key file cannot be deleted; files moved
     * so far stay moved and the key is kept, so trying again picks up where this stopped.
     */
    fun startFresh(dbFile: File, keyFile: File, nowMillis: Long): List<File> {
        val moved = DATABASE_SUFFIXES.mapNotNull { suffix ->
            val file = File(dbFile.path + suffix)
            if (!file.exists()) return@mapNotNull null
            val target = lostName(file, nowMillis)
            if (!file.renameTo(target)) throw IOException("could not move ${file.name} aside")
            target
        }
        listOf(keyFile, File(keyFile.path + ".tmp")).forEach { key ->
            if (key.exists() && !key.delete()) throw IOException("could not delete ${key.name}")
        }
        deleteWrappingKey()
        return moved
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

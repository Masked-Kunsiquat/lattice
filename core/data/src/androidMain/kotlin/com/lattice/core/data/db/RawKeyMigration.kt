package com.lattice.core.data.db

import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import java.io.File
import java.io.FileOutputStream

/** The suffix of the copy of the database kept while [RawKeyMigration] rekeys it (`.tmp` while written). */
internal const val PRE_RAW_KEY_SUFFIX = ".pre-rawkey"

private val HEX = "0123456789abcdef".toCharArray()

/**
 * The SQLCipher raw-key literal for [key], as the ASCII bytes of `x'<lowercase hex>'`. SQLCipher
 * uses such a key as it is, with no key derivation: [key] is 32 random bytes, so stretching it
 * (PBKDF2, 256,000 iterations on every connection) only cost time. The caller zeroes the result.
 */
internal fun rawKeyLiteral(key: ByteArray): ByteArray {
    val out = ByteArray(key.size * 2 + 3)
    out[0] = 'x'.code.toByte()
    out[1] = '\''.code.toByte()
    key.forEachIndexed { i, b ->
        val v = b.toInt() and 0xff
        out[2 + i * 2] = HEX[v ushr 4].code.toByte()
        out[3 + i * 2] = HEX[v and 0x0f].code.toByte()
    }
    out[out.size - 1] = '\''.code.toByte()
    return out
}

/**
 * Moves a database keyed the old way (the 32 bytes as a passphrase, so every connection ran
 * PBKDF2) to the raw key, once. Crash-safe at every step: a complete copy of the old file is kept
 * as `<file>.pre-rawkey` until the raw key is confirmed, and every start tries both keys, so an
 * interrupted move still opens. Never logs or keeps the key.
 */
internal object RawKeyMigration {

    /**
     * Makes [file] open with [key] as a raw key if it can, and returns the password to open it with
     * now (the caller zeroes it): the raw-key literal, or a copy of [key] for a database still keyed
     * with it as a passphrase because the move could not finish this time (low storage, say; the
     * next start tries again). Throws when [file] opens with neither key: SQLCipher's
     * [SQLiteNotADatabaseException] for a wrong key, and any other error (one that says nothing
     * about the key) as it came. [key] is not zeroed.
     */
    fun ensure(file: File, key: ByteArray): ByteArray {
        val raw = rawKeyLiteral(key)
        try {
            settleLeftovers(file, key, raw)
            if (!file.exists() || opens(file, raw)) return raw.copyOf()
            try {
                migrate(file, key, raw)
                return raw.copyOf()
            } catch (e: Exception) {
                try {
                    settleLeftovers(file, key, raw)
                    if (opens(file, raw)) return raw.copyOf()
                    if (opens(file, key)) return key.copyOf()
                } catch (again: Exception) {
                    e.addSuppressed(again)
                }
                throw e
            }
        } finally {
            raw.fill(0)
        }
    }

    private fun copyOf(file: File) = File(file.path + PRE_RAW_KEY_SUFFIX)

    private fun tmpCopyOf(file: File) = File(file.path + PRE_RAW_KEY_SUFFIX + ".tmp")

    /**
     * A copy that was never finished is dropped. A finished one is dropped if the file opens with
     * either key, and put back only if the file is missing or SQLCipher says it opens with neither;
     * any other error leaves everything in place and is thrown.
     */
    private fun settleLeftovers(file: File, key: ByteArray, raw: ByteArray) {
        tmpCopyOf(file).deleteRecursively()
        val copy = copyOf(file)
        if (!copy.exists()) return
        if (file.exists() && (opens(file, raw) || opens(file, key))) {
            dropCopy(copy)
            return
        }
        restore(file, copy)
    }

    /** Throws [SQLiteNotADatabaseException] for a wrong key before anything is written. */
    private fun migrate(file: File, key: ByteArray, raw: ByteArray) {
        withOpen(file, key) { db ->
            // Everything into the main file, which then stands alone: the copy is that one file.
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            db.query("PRAGMA journal_mode=DELETE").use { it.moveToFirst() }
        }
        val copy = copyOf(file)
        val tmp = tmpCopyOf(file)
        file.inputStream().use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output)
                output.fd.sync()
            }
        }
        check(tmp.renameTo(copy)) { "Could not keep a copy of the database before rekeying it" }
        val newKey = raw.copyOf()
        try {
            withOpen(file, key) { db -> db.changePassword(newKey) }
        } finally {
            newKey.fill(0)
        }
        // Confirms the raw key before the copy goes (a failure here is settled by the caller), and
        // leaves write-ahead logging on, as Room has it, so later checks change nothing.
        withOpen(file, raw, SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING) { db ->
            db.query("PRAGMA user_version").use { it.moveToFirst() }
        }
        dropCopy(copy)
    }

    /**
     * Deletes the copy of a database that opens, or throws: a copy left beside it could later be
     * put back over newer data, so the start stops rather than carry on with it there.
     */
    private fun dropCopy(copy: File) {
        check(copy.delete() || !copy.exists()) { "Could not delete the database copy" }
    }

    /**
     * Puts the kept copy back as [file]. A [file] that is there (it opens with neither key) is
     * renamed to `<file>.unopenable` first, never deleted, and only then are its sidecars (a hot
     * journal included) removed, so an interruption at any point leaves either the copy or the
     * damaged file with its journal, and the next start settles it again.
     */
    private fun restore(file: File, copy: File) {
        if (file.exists()) {
            var aside = File(file.path + UNOPENABLE_SUFFIX)
            var n = 2
            while (aside.exists()) aside = File(file.path + UNOPENABLE_SUFFIX + "-" + n++)
            check(file.renameTo(aside)) { "Could not set the unopenable database aside" }
        }
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
        File(file.path + "-journal").delete()
        check(copy.renameTo(file)) { "Could not put the database copy back" }
    }

    /**
     * Whether [file] opens with [password]: false only when SQLCipher says it is not a database
     * with that key; any other failure (a lock, a full disk, an I/O error) is thrown. The check
     * opens the file as Room does, with write-ahead logging, so it changes no journal mode; while
     * a rollback journal is there (only during a move) it opens without, so SQLite rolls it back.
     */
    private fun opens(file: File, password: ByteArray): Boolean = try {
        val wal = !File(file.path + "-journal").exists()
        withOpen(file, password, if (wal) SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING else SQLiteDatabase.OPEN_READWRITE) { db ->
            db.query("PRAGMA user_version").use { it.moveToFirst() }
        }
        true
    } catch (e: SQLiteNotADatabaseException) {
        false
    }

    /**
     * Opens [file] with a copy of [password], runs [block] and closes it. The copy is zeroed
     * afterwards, whether or not it opened: SQLCipher's `openDatabase` keeps the array it is given
     * and never clears it.
     */
    private fun <T> withOpen(file: File, password: ByteArray, flags: Int = SQLiteDatabase.OPEN_READWRITE, block: (SQLiteDatabase) -> T): T {
        val copy = password.copyOf()
        try {
            return SQLiteDatabase.openDatabase(file.path, copy, null, flags, null, null).use(block)
        } finally {
            copy.fill(0)
        }
    }
}

/** Where [RawKeyMigration] keeps a database that opened with neither key when it put the copy back. */
internal const val UNOPENABLE_SUFFIX = ".unopenable"

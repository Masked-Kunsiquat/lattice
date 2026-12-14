package com.lattice.core.data.db

import net.zetetic.database.sqlcipher.SQLiteDatabase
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
     * Returns when [file] is missing or opens with [key] as a raw key, migrating it first if it
     * opens only with [key] as a passphrase. Throws the passphrase open's exception (SQLite's "file
     * is not a database" for a wrong key) when it opens with neither. [key] is not zeroed.
     */
    fun ensure(file: File, key: ByteArray) {
        val raw = rawKeyLiteral(key)
        try {
            settleLeftovers(file, key, raw)
            if (!file.exists() || opens(file, raw)) return
            migrate(file, key, raw)
        } finally {
            raw.fill(0)
        }
    }

    private fun copyOf(file: File) = File(file.path + PRE_RAW_KEY_SUFFIX)

    private fun tmpCopyOf(file: File) = File(file.path + PRE_RAW_KEY_SUFFIX + ".tmp")

    /** A copy that was never finished is dropped; a finished one is put back only if the file opens with neither key. */
    private fun settleLeftovers(file: File, key: ByteArray, raw: ByteArray) {
        tmpCopyOf(file).delete()
        val copy = copyOf(file)
        if (!copy.exists()) return
        if (file.exists() && (opens(file, raw) || opens(file, key))) {
            copy.delete()
            return
        }
        restore(file, copy)
    }

    private fun migrate(file: File, key: ByteArray, raw: ByteArray) {
        // Throws for a wrong key, before anything is written.
        open(file, key).use { db ->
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
        try {
            val newKey = raw.copyOf()
            try {
                open(file, key).use { db -> db.changePassword(newKey) }
            } finally {
                newKey.fill(0)
            }
            open(file, raw).use { db -> db.query("PRAGMA user_version").use { it.moveToFirst() } }
        } catch (e: Exception) {
            restore(file, copy)
            throw e
        }
        copy.delete()
    }

    /** Puts the kept copy back over [file] (which opens with neither key) and its sidecars. */
    private fun restore(file: File, copy: File) {
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
        File(file.path + "-journal").delete()
        check(copy.renameTo(file)) { "Could not put the database copy back" }
    }

    private fun opens(file: File, password: ByteArray): Boolean = try {
        open(file, password).use { db -> db.query("PRAGMA user_version").use { it.moveToFirst() } }
        true
    } catch (e: Exception) {
        false
    }

    /** [password] is copied: SQLCipher zeroes the array it is given. */
    private fun open(file: File, password: ByteArray): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.path, password.copyOf(), null, SQLiteDatabase.OPEN_READWRITE, null, null)
}

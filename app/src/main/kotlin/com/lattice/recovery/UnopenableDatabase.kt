package com.lattice.recovery

import com.lattice.core.data.db.DatabaseKeyLostException

/**
 * True if this failure, or anything in its cause chain, means the database cannot be opened with
 * the key this device has: the key is lost ([DatabaseKeyLostException]), or it unwrapped but does
 * not match the database, which SQLCipher reports as SQLite's "file is not a database"
 * (SQLITE_NOTADB). Both go to [KeyLostScreen] instead of crashing on every start.
 *
 * The SQLCipher case is matched on the message: the exception class differs by layer (Room may
 * wrap it), but SQLite's error text does not.
 */
fun Throwable.isUnopenableDatabase(): Boolean =
    generateSequence(this) { it.cause }.take(MAX_CAUSES).any { cause ->
        cause is DatabaseKeyLostException ||
            cause.message?.contains(NOT_A_DATABASE, ignoreCase = true) == true
    }

private const val NOT_A_DATABASE = "file is not a database"

/** Guards against a cause cycle. */
private const val MAX_CAUSES = 32

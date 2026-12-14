package com.lattice.core.data.db

import android.content.Context
import androidx.room.Room
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Android singleton state behind [getDatabase] and [closeAndReset]. */
private object LatticeDatabaseHolder {
    @Volatile
    var instance: LatticeDatabase? = null
}

/**
 * Closes the current connection and clears the singleton so the next [getDatabase] builds a fresh
 * instance. Used before the process restart that follows an import (the import itself runs in
 * place, in one transaction; the restart exists because ViewModel and Koin state is stale), and by
 * the key-lost "Start fresh" recovery before it moves the database files aside.
 *
 * The Koin-held [LatticeDatabase] and DAOs are stale after a reset (they point at the closed
 * instance), so callers must restart the process afterwards; recreating the activity is not enough.
 */
fun LatticeDatabase.Companion.closeAndReset() {
    synchronized(LatticeDatabaseHolder) {
        LatticeDatabaseHolder.instance?.close()
        LatticeDatabaseHolder.instance = null
    }
}

/**
 * The singleton, SQLCipher-encrypted [LatticeDatabase]. Encryption goes through Room's
 * `openHelperFactory` (SupportSQLite compat mode); no driver is set, so a plain database is
 * never created silently.
 */
fun LatticeDatabase.Companion.getDatabase(context: Context): LatticeDatabase {
    return LatticeDatabaseHolder.instance ?: synchronized(LatticeDatabaseHolder) {
        LatticeDatabaseHolder.instance ?: run {
            val appContext = context.applicationContext
            System.loadLibrary("sqlcipher")
            val key = DatabaseKeyStore(appContext).passphrase()
            val file = appContext.getDatabasePath(LATTICE_DATABASE_NAME)
            // The 32 random bytes are a raw key: no key derivation, so a connection opens in
            // milliseconds. A database from an earlier version, keyed with them as a passphrase, is
            // moved over first (once; if the move cannot finish, this run uses the passphrase).
            val password = try {
                RawKeyMigration.ensure(file, key)
            } finally {
                key.fill(0)
            }
            // SQLCipher zeroes the array it is given once it has opened.
            val factory = SupportOpenHelperFactory(password)
            val instance = Room.databaseBuilder<LatticeDatabase>(appContext, file.absolutePath)
                .openHelperFactory(factory)
                .configureLatticeDatabase()
                .build()
            LatticeDatabaseHolder.instance = instance
            instance
        }
    }
}

/**
 * Opens the singleton's connection now with a cheap `PRAGMA user_version` read, so a lost or wrong
 * key fails here (at start-up, where MainActivity can show the recovery screen) rather than in a
 * later query. Throws whatever opening throws: [DatabaseKeyLostException] for a lost key, or
 * SQLCipher's SQLiteException "file is not a database" for a key that does not match.
 */
fun LatticeDatabase.Companion.checkOpens(context: Context) {
    getDatabase(context).openHelper.readableDatabase.query("PRAGMA user_version").use { it.moveToFirst() }
}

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
 * instance. Used before the import replaces the database file.
 *
 * The Koin-held [LatticeDatabase] and DAOs are stale after a reset (they point at the closed
 * instance), so callers must restart the process or recreate the activity afterwards.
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
            val passphrase = DatabaseKeyStore(appContext).passphrase()
            // clearPassphrase = true (default) lets SQLCipher zero the array after it opens.
            val factory = SupportOpenHelperFactory(passphrase)
            val instance = Room.databaseBuilder<LatticeDatabase>(
                appContext,
                appContext.getDatabasePath(LATTICE_DATABASE_NAME).absolutePath,
            )
                .openHelperFactory(factory)
                .configureLatticeDatabase()
                .build()
            LatticeDatabaseHolder.instance = instance
            instance
        }
    }
}

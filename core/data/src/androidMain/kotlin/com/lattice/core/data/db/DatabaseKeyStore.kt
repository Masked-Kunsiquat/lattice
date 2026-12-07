package com.lattice.core.data.db

import android.content.Context
import java.io.File

/**
 * Holds the database passphrase: 32 random bytes, wrapped by an Android Keystore AES-256-GCM key
 * (alias [KEY_ALIAS]) and stored as `[iv length][iv][ciphertext]` in `noBackupFilesDir/db.key`
 * (see [WrappedKeyFile]). The wrapping key never leaves the Keystore, so the file is useless off
 * this device. The passphrase is never logged. Callers should zero the returned array once handed
 * to SQLCipher.
 */
class DatabaseKeyStore(
    context: Context,
    private val databaseFile: File = context.applicationContext.getDatabasePath(LATTICE_DATABASE_NAME),
) {
    private val wrapped = WrappedKeyFile(keyFile(context), KEY_ALIAS, "Could not persist the database key")

    /**
     * Returns the passphrase, creating and persisting it on first use. A fresh copy each call.
     *
     * @throws DatabaseKeyLostException if the key cannot be recovered: the key file is corrupt, the
     * Keystore key is gone, or the database exists but its key file does not. The database file is
     * never deleted or overwritten here.
     */
    @Synchronized
    fun passphrase(): ByteArray {
        try {
            wrapped.load()?.let { return it }
            if (databaseFile.exists()) {
                throw DatabaseKeyLostException("Database exists but its key file is missing")
            }
            return wrapped.create()
        } catch (e: WrappedKeyLostException) {
            val message = if (e.keystoreKeyGone) "Keystore key is gone; the database cannot be decrypted" else e.message.orEmpty()
            throw DatabaseKeyLostException(message, e.cause)
        }
    }

    companion object {
        private const val KEY_ALIAS = "lattice_db_wrap"
        private const val KEY_FILE_NAME = "db.key"

        /** `noBackupFilesDir/db.key`, the wrapped passphrase (its `.tmp` sibling is written first). */
        fun keyFile(context: Context): File = File(context.applicationContext.noBackupFilesDir, KEY_FILE_NAME)

        /** For the key-lost "Start fresh" recovery only; see [WrappedKeyFile.dropAliasIfUnusable]. */
        fun dropWrappingKeyIfUnusable() = WrappedKeyFile.dropAliasIfUnusable(KEY_ALIAS)
    }
}

/** The database key cannot be recovered; the encrypted database is left untouched. */
class DatabaseKeyLostException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

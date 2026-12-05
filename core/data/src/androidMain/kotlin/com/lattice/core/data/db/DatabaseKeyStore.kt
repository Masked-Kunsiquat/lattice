package com.lattice.core.data.db

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Holds the database passphrase: 32 random bytes, wrapped by an Android Keystore AES-256-GCM key
 * (alias [KEY_ALIAS]) and stored as `[iv length][iv][ciphertext]` in `noBackupFilesDir/db.key`.
 * The wrapping key never leaves the Keystore, so the file is useless off this device.
 * The passphrase is never logged. Callers should zero the returned array once handed to SQLCipher.
 */
class DatabaseKeyStore(
    context: Context,
    private val databaseFile: File = context.applicationContext.getDatabasePath(LATTICE_DATABASE_NAME),
) {
    private val keyFile = keyFile(context)

    /**
     * Returns the passphrase, creating and persisting it on first use. A fresh copy each call.
     *
     * @throws DatabaseKeyLostException if the key cannot be recovered: the key file is corrupt, the
     * Keystore key is gone, or the database exists but its key file does not. The database file is
     * never deleted or overwritten here.
     */
    @Synchronized
    fun passphrase(): ByteArray {
        if (keyFile.exists()) return unwrap(keyFile.readBytes())
        if (databaseFile.exists()) {
            throw DatabaseKeyLostException("Database exists but its key file is missing")
        }
        val passphrase = ByteArray(PASSPHRASE_BYTES).also { SecureRandom().nextBytes(it) }
        val blob = wrap(passphrase)
        val tmp = File(keyFile.parentFile, "$KEY_FILE_NAME.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(blob)
            out.fd.sync()
        }
        check(tmp.renameTo(keyFile)) { "Could not persist the database key" }
        return passphrase
    }

    private fun wrap(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, createWrappingKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        return byteArrayOf(iv.size.toByte()) + iv + ct
    }

    private fun unwrap(blob: ByteArray): ByteArray {
        try {
            if (blob.isEmpty()) throw DatabaseKeyLostException("key file corrupt")
            val ivLen = blob[0].toInt()
            if (ivLen != GCM_IV_BYTES || blob.size < 1 + ivLen + TAG_BITS / 8) {
                throw DatabaseKeyLostException("key file corrupt")
            }
            val iv = blob.copyOfRange(1, 1 + ivLen)
            val ct = blob.copyOfRange(1 + ivLen, blob.size)
            val key = existingWrappingKey()
                ?: throw DatabaseKeyLostException("Keystore key is gone; the database cannot be decrypted")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            try {
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                return cipher.doFinal(ct)
            } catch (e: GeneralSecurityException) {
                throw DatabaseKeyLostException("key file cannot be decrypted with the Keystore key", e)
            }
        } finally {
            blob.fill(0)
        }
    }

    /**
     * Decrypt path: never generates a key. A Keystore that refuses to load or hand back the key
     * (UnrecoverableKeyException, KeyStoreException, ...) means the key is lost, the same as a
     * missing one; the cause is attached and no key material is in the message.
     */
    private fun existingWrappingKey(): SecretKey? = try {
        androidKeyStore().getKey(KEY_ALIAS, null) as? SecretKey
    } catch (e: GeneralSecurityException) {
        throw DatabaseKeyLostException("Keystore key cannot be read", e)
    } catch (e: IOException) {
        throw DatabaseKeyLostException("Keystore cannot be loaded", e)
    }

    /** Create path only. */
    private fun createWrappingKey(): SecretKey {
        existingWrappingKey()?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "lattice_db_wrap"
        private const val KEY_FILE_NAME = "db.key"

        /** `noBackupFilesDir/db.key`, the wrapped passphrase (its `.tmp` sibling is written first). */
        fun keyFile(context: Context): File = File(context.applicationContext.noBackupFilesDir, KEY_FILE_NAME)

        /**
         * For the key-lost "Start fresh" recovery only. Keeps the Keystore wrapping key if it
         * still works, so an old `db.key` set aside by the recovery can still be unwrapped (the
         * failure may have been transient); the next start wraps its new passphrase with it.
         * Deletes it only if it cannot be read or cannot encrypt, since the next start could not
         * create a key file with it either. Once deleted, any old `db.key` is unrecoverable.
         */
        fun dropWrappingKeyIfUnusable() {
            val usable = try {
                val keyStore = androidKeyStore()
                val key = keyStore.getKey(KEY_ALIAS, null) as? SecretKey ?: return
                Cipher.getInstance(TRANSFORMATION).init(Cipher.ENCRYPT_MODE, key)
                true
            } catch (e: GeneralSecurityException) {
                false
            } catch (e: IOException) {
                false
            }
            if (!usable) androidKeyStore().deleteEntry(KEY_ALIAS)
        }

        private fun androidKeyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val GCM_IV_BYTES = 12
        private const val PASSPHRASE_BYTES = 32
    }
}

/** The database key cannot be recovered; the encrypted database is left untouched. */
class DatabaseKeyLostException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

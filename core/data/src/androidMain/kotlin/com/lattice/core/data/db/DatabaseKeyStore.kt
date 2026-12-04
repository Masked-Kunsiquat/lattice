package com.lattice.core.data.db

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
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
class DatabaseKeyStore(context: Context) {
    private val keyFile = File(context.applicationContext.noBackupFilesDir, KEY_FILE_NAME)

    /** Returns the passphrase, creating and persisting it on first use. A fresh copy each call. */
    @Synchronized
    fun passphrase(): ByteArray {
        if (keyFile.exists()) return unwrap(keyFile.readBytes())
        val passphrase = ByteArray(PASSPHRASE_BYTES).also { SecureRandom().nextBytes(it) }
        val tmp = File(keyFile.parentFile, "$KEY_FILE_NAME.tmp")
        tmp.writeBytes(wrap(passphrase))
        check(tmp.renameTo(keyFile)) { "Could not persist the database key" }
        return passphrase
    }

    private fun wrap(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        return byteArrayOf(iv.size.toByte()) + iv + ct
    }

    private fun unwrap(blob: ByteArray): ByteArray {
        val ivLen = blob[0].toInt()
        val iv = blob.copyOfRange(1, 1 + ivLen)
        val ct = blob.copyOfRange(1 + ivLen, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(ct)
    }

    private fun wrappingKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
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

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "lattice_db_wrap"
        const val KEY_FILE_NAME = "db.key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val PASSPHRASE_BYTES = 32
    }
}

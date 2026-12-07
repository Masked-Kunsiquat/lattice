package com.lattice.core.data.db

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
 * A 32-byte random key wrapped by an Android Keystore AES-256-GCM key ([alias]) and stored as
 * `[iv length][iv][ciphertext]` in [file], written through a `<name>.tmp` sibling. The wrapping key
 * never leaves the Keystore, so the file is useless off this device. Keys are never logged; callers
 * zero the returned arrays when done.
 */
internal class WrappedKeyFile(
    private val file: File,
    private val alias: String,
    private val persistFailure: String = "Could not persist the key file",
) {

    /**
     * The key, or null if [file] does not exist. A fresh array each call.
     *
     * @throws WrappedKeyLostException if the file exists but cannot be unwrapped. The file is never touched.
     */
    fun load(): ByteArray? = if (file.exists()) unwrap(file.readBytes()) else null

    /** Makes a new random key, wraps it, replaces [file] (atomically, via `.tmp`) and returns it. */
    fun create(): ByteArray {
        val key = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        try {
            save(key)
        } catch (e: Throwable) {
            key.fill(0)
            throw e
        }
        return key
    }

    /**
     * Wraps [key] (making the Keystore key if it is missing) and writes it to a `.tmp` sibling;
     * only then runs [beforeReplace] and renames the `.tmp` over [file]. A failure to wrap or
     * write changes nothing. [key] is not zeroed.
     */
    fun save(key: ByteArray, beforeReplace: () -> Unit = {}) {
        val blob = wrap(key)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(blob)
            out.fd.sync()
        }
        beforeReplace()
        check(tmp.renameTo(file)) { persistFailure }
    }

    /**
     * Whether the Keystore holds [alias]. False only when the alias is definitely absent.
     *
     * @throws java.security.GeneralSecurityException or [IOException] if the Keystore cannot be
     * loaded or read (possibly transient; never read as "absent").
     */
    fun aliasExists(): Boolean = androidKeyStore().containsAlias(alias)

    private fun wrap(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, createWrappingKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        return byteArrayOf(iv.size.toByte()) + iv + ct
    }

    private fun unwrap(blob: ByteArray): ByteArray {
        try {
            if (blob.isEmpty()) throw WrappedKeyLostException("key file corrupt")
            val ivLen = blob[0].toInt()
            if (ivLen != GCM_IV_BYTES || blob.size < 1 + ivLen + TAG_BITS / 8) {
                throw WrappedKeyLostException("key file corrupt")
            }
            val iv = blob.copyOfRange(1, 1 + ivLen)
            val ct = blob.copyOfRange(1 + ivLen, blob.size)
            val key = existingWrappingKey()
                ?: throw WrappedKeyLostException("Keystore key is gone", keystoreKeyGone = true)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            try {
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                return cipher.doFinal(ct)
            } catch (e: GeneralSecurityException) {
                throw WrappedKeyLostException("key file cannot be decrypted with the Keystore key", e)
            }
        } finally {
            blob.fill(0)
        }
    }

    /** Decrypt path: never generates a key. A Keystore that refuses to hand it back means it is lost. */
    private fun existingWrappingKey(): SecretKey? = try {
        androidKeyStore().getKey(alias, null) as? SecretKey
    } catch (e: GeneralSecurityException) {
        throw WrappedKeyLostException("Keystore key cannot be read", e)
    } catch (e: IOException) {
        throw WrappedKeyLostException("Keystore cannot be loaded", e)
    }

    /** Create path only. */
    private fun createWrappingKey(): SecretKey {
        existingWrappingKey()?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val GCM_IV_BYTES = 12
        private const val KEY_BYTES = 32

        /**
         * For key-lost recovery only. Keeps the Keystore key [alias] if it still works, so an old key
         * file set aside by the recovery can still be unwrapped (the failure may have been transient).
         * Deletes it only if it cannot be read or cannot encrypt, since a new key file could not be
         * created with it either. Once deleted, any old key file is unrecoverable.
         */
        fun dropAliasIfUnusable(alias: String) {
            val usable = try {
                val key = androidKeyStore().getKey(alias, null) as? SecretKey ?: return
                Cipher.getInstance(TRANSFORMATION).init(Cipher.ENCRYPT_MODE, key)
                true
            } catch (e: GeneralSecurityException) {
                false
            } catch (e: IOException) {
                false
            }
            if (!usable) androidKeyStore().deleteEntry(alias)
        }

        private fun androidKeyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }
}

/** The wrapped key cannot be recovered (corrupt file, Keystore key gone or unreadable). */
internal class WrappedKeyLostException(
    message: String,
    cause: Throwable? = null,
    /** The Keystore wrapping key is missing (as opposed to a corrupt file or an unreadable Keystore). */
    val keystoreKeyGone: Boolean = false,
) : IllegalStateException(message, cause)

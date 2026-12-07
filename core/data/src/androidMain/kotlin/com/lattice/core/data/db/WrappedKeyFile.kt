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
    /** The final `.tmp` → [file] rename (replaces atomically on Android); injectable for tests. */
    private val move: (File, File) -> Boolean = { from, to -> from.renameTo(to) },
    /**
     * Photo key only (the database key keeps its behaviour): a complete `.tmp` is the newest write
     * of the key when [file] does not unwrap, so [load] finishes that write instead of letting a
     * new key be made; and a write never overwrites an existing `.tmp` (it is set aside first).
     */
    private val recoverTmp: Boolean = false,
) {
    private val tmp = File(file.parentFile, "${file.name}.tmp")

    /**
     * The key, or null if [file] does not exist. A fresh array each call.
     *
     * @throws WrappedKeyLostException if the file exists but cannot be unwrapped. The file is never touched.
     */
    fun load(): ByteArray? {
        if (recoverTmp) finishInterruptedWrite()?.let { return it }
        return if (file.exists()) unwrap(file.readBytes()) else null
    }

    /**
     * A `.tmp` that unwraps while [file] is missing or does not unwrap: a write that stopped before
     * its final rename (a crash, or a refused rename). [file] is copied aside ([copyAside]), then
     * the `.tmp` replaces it and its key is returned. Null if there is nothing to finish. A `.tmp`
     * that does not unwrap, or one that [file] already matches, is left to [save].
     */
    private fun finishInterruptedWrite(): ByteArray? {
        if (!tmp.exists()) return null
        val fromTmp = try {
            unwrap(tmp.readBytes())
        } catch (_: WrappedKeyLostException) {
            return null
        }
        val current = if (file.exists()) {
            try {
                unwrap(file.readBytes())
            } catch (_: WrappedKeyLostException) {
                null
            }
        } else {
            null
        }
        if (current != null) {
            // The file works and wins; a .tmp holding the same key is redundant.
            if (current.contentEquals(fromTmp)) tmp.delete()
            fromTmp.fill(0)
            return current
        }
        try {
            copyAside(file.lastModified())
            check(move(tmp, file)) { persistFailure }
        } catch (e: Throwable) {
            fromTmp.fill(0)
            throw e
        }
        return fromTmp
    }

    /** Makes a new random key, wraps it, replaces [file] (atomically, via `.tmp`) and returns it. */
    fun create(beforeReplace: () -> Unit = {}): ByteArray {
        val key = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        try {
            save(key, beforeReplace)
        } catch (e: Throwable) {
            key.fill(0)
            throw e
        }
        return key
    }

    /**
     * Wraps [key] (making the Keystore key if it is missing) and writes it to a `.tmp` sibling;
     * only then runs [beforeReplace] and renames the `.tmp` over [file] (an atomic replace on
     * Android: [file] is either the old or the new copy, never missing). A failure to wrap or
     * write changes nothing; a failed final rename leaves [file] as it was and the complete
     * `.tmp` for [load] to finish. [key] is not zeroed.
     */
    fun save(key: ByteArray, beforeReplace: () -> Unit = {}) {
        val blob = wrap(key)
        if (recoverTmp && tmp.exists()) {
            // Never overwrite a .tmp: it may be the only complete copy of a key.
            var stale = File(tmp.parentFile, "${tmp.name}.stale-1")
            var n = 2
            while (stale.exists()) stale = File(tmp.parentFile, "${tmp.name}.stale-${n++}")
            check(tmp.renameTo(stale)) { persistFailure }
        }
        FileOutputStream(tmp).use { out ->
            out.write(blob)
            out.fd.sync()
        }
        beforeReplace()
        check(move(tmp, file)) { persistFailure }
    }

    /**
     * Copies [file] (if it exists) to `<name>.lost-<suffixMillis>` (a counter is added if taken),
     * durably, unless a `<name>.lost-*` copy with the same bytes already exists. The original is
     * never moved or deleted here.
     */
    fun copyAside(suffixMillis: Long) {
        if (!file.exists()) return
        val bytes = file.readBytes()
        val dir = file.parentFile ?: return
        val prefix = "${file.name}.lost-"
        val same = dir.listFiles().orEmpty().any { it.isFile && it.name.startsWith(prefix) && it.readBytes().contentEquals(bytes) }
        if (same) return
        var target = File(dir, "$prefix$suffixMillis")
        var n = 1
        while (target.exists()) target = File(dir, "$prefix$suffixMillis-${n++}")
        FileOutputStream(target).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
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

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
     * new key be made; and a write never overwrites an existing `.tmp`: one that still unwraps
     * makes the write refuse, and only a broken one is set aside (`.stale-N`).
     */
    private val recoverTmp: Boolean = false,
    /**
     * Reads the Keystore entry for an alias: null only when it is confirmed absent; a failure
     * throws. Injectable for tests.
     */
    private val keyLookup: (String) -> java.security.Key? = { androidKeyStore().getKey(it, null) },
) {
    private val tmp = File(file.parentFile, "${file.name}.tmp")

    /**
     * The key, or null if [file] does not exist. A fresh array each call. With [recoverTmp], an
     * interrupted write is finished first ([finishInterruptedWrite]), which may replace [file];
     * otherwise [file] is never touched.
     *
     * @throws WrappedKeyLostException if the file exists but cannot be unwrapped.
     */
    fun load(): ByteArray? {
        if (recoverTmp) finishInterruptedWrite()?.let { return it }
        return if (file.exists()) unwrap(file.readBytes()) else null
    }

    /**
     * A `.tmp` that unwraps while [file] is missing or broken ([WrappedKeyLostException.broken]:
     * corrupt, its Keystore key gone, or its decryption failed): a write that stopped before its
     * final rename (a crash, or a refused rename). [file] is copied aside ([copyAside]), then the
     * `.tmp` replaces it and its key is returned. Returns [file]'s key if [file] works (it wins).
     * Null if there is no `.tmp`, the `.tmp` is broken, or [recoverTmp] is off.
     *
     * @throws WrappedKeyLostException if the Keystore cannot be read or loaded (possibly
     * transient): nothing is decided or changed then.
     */
    fun finishInterruptedWrite(): ByteArray? {
        if (!recoverTmp || !tmp.exists()) return null
        val fromTmp = try {
            unwrap(tmp.readBytes())
        } catch (e: WrappedKeyLostException) {
            if (e.broken) return null
            throw e
        }
        val current = if (file.exists()) {
            try {
                unwrap(file.readBytes())
            } catch (e: WrappedKeyLostException) {
                if (!e.broken) {
                    fromTmp.fill(0)
                    throw e
                }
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
            syncDir()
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
            // Never overwrite a .tmp, and never set aside one that unwraps: it may be the only
            // complete copy of the key. Only a broken one goes aside.
            val usable = try {
                unwrap(tmp.readBytes()).fill(0)
                true
            } catch (e: WrappedKeyLostException) {
                if (!e.broken) throw e
                false
            }
            check(!usable) { "An unfinished key write must be finished first" }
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
        syncDir()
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
        syncDir()
    }

    /** Makes renames and new files in [file]'s folder durable; best effort (some hosts refuse). */
    private fun syncDir() {
        val dir = file.parentFile ?: return
        try {
            java.nio.channels.FileChannel.open(dir.toPath(), java.nio.file.StandardOpenOption.READ).use { it.force(true) }
        } catch (_: Exception) {
            // not every file system lets a folder be opened or forced
        }
    }

    /**
     * Whether the Keystore holds [alias]. False only when the alias is confirmed absent: the entry
     * lookup returned nothing. Not `containsAlias`, which can return false when the Keystore's
     * metadata lookup fails (seen on Android 14).
     *
     * @throws java.security.GeneralSecurityException or [IOException] if the Keystore cannot be
     * loaded or read (possibly transient; never read as "absent").
     */
    fun aliasExists(): Boolean = keyLookup(alias) != null

    private fun wrap(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, createWrappingKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        return byteArrayOf(iv.size.toByte()) + iv + ct
    }

    private fun unwrap(blob: ByteArray): ByteArray {
        try {
            if (blob.isEmpty()) throw WrappedKeyLostException("key file corrupt", broken = true)
            val ivLen = blob[0].toInt()
            if (ivLen != GCM_IV_BYTES || blob.size < 1 + ivLen + TAG_BITS / 8) {
                throw WrappedKeyLostException("key file corrupt", broken = true)
            }
            val iv = blob.copyOfRange(1, 1 + ivLen)
            val ct = blob.copyOfRange(1 + ivLen, blob.size)
            val key = existingWrappingKey()
                ?: throw WrappedKeyLostException("Keystore key is gone", keystoreKeyGone = true, broken = true)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            try {
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            } catch (e: GeneralSecurityException) {
                throw WrappedKeyLostException("Keystore key cannot be used", e)
            }
            try {
                return cipher.doFinal(ct)
            } catch (e: javax.crypto.AEADBadTagException) {
                // The tag does not match: this file was not wrapped by this key (or is damaged).
                throw WrappedKeyLostException("key file cannot be decrypted with the Keystore key", e, broken = true)
            } catch (e: GeneralSecurityException) {
                throw WrappedKeyLostException("key file cannot be decrypted with the Keystore key", e)
            }
        } finally {
            blob.fill(0)
        }
    }

    /** Decrypt path: never generates a key. A Keystore that refuses to hand it back means it is lost. */
    private fun existingWrappingKey(): SecretKey? = try {
        keyLookup(alias) as? SecretKey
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
    /**
     * The file itself can never be unwrapped: corrupt, its Keystore key gone, or its decryption
     * failed (GCM tag mismatch). False when the Keystore could not be read or loaded, which may be
     * transient.
     */
    val broken: Boolean = false,
) : IllegalStateException(message, cause)

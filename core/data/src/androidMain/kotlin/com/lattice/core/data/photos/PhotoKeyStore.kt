package com.lattice.core.data.photos

import android.content.Context
import com.lattice.core.data.db.WrappedKeyFile
import com.lattice.core.data.db.WrappedKeyLostException
import java.io.File

/**
 * The photo key: 32 random bytes wrapped by Keystore AES-GCM alias `lattice_photo_wrap`, in
 * `noBackupFilesDir/photo.key`. Created on first use. A file that exists but cannot be unwrapped
 * throws [PhotoKeyLostException] and is never replaced here; only [replaceUnusable] replaces a
 * key, and only one that is definitely gone (missing file or missing Keystore alias).
 * [bytes] returns a fresh copy each call (the cipher zeroes it). The key is never logged.
 */
class PhotoKeyStore(
    context: Context,
    private val file: File = keyFile(context),
    private val alias: String = KEY_ALIAS,
) : PhotoKey {
    private val wrapped = WrappedKeyFile(file, alias)
    // Cached so every thumbnail decrypt does not unwrap through the Keystore; bytes() hands out copies.
    private var cached: ByteArray? = null

    @Synchronized
    override fun bytes(): ByteArray {
        cached?.let { return it.copyOf() }
        val key = try {
            wrapped.load() ?: wrapped.create()
        } catch (e: WrappedKeyLostException) {
            throw PhotoKeyLostException(e.message.orEmpty(), e.cause)
        }
        cached = key
        return key.copyOf()
    }

    /**
     * For a zip import, before it stages photos. Replaces the key ONLY when it is definitely gone:
     * `photo.key` is missing (a key is made), or the Keystore alias does not exist (the file can
     * never be unwrapped again: it is set aside as `photo.key.lost-<nowMillis>`, never overwritten
     * or deleted, and a new key is made). A key that works is kept.
     *
     * Any other failure (a file that does not unwrap, an unreadable Keystore, which may be
     * transient) is tried [ATTEMPTS] times and then thrown, with nothing renamed, deleted or
     * created: a working key must never be set aside because the Keystore hiccuped. The Keystore
     * alias is never deleted here.
     *
     * @param nowMillis from the app's `AppClock`.
     * @throws PhotoKeyLostException if the key exists but cannot be unlocked, or a new key cannot be made.
     */
    @Synchronized
    fun replaceUnusable(nowMillis: Long) {
        cached?.let { key ->
            keepCached(key, nowMillis)
            return
        }
        var failure: Throwable? = null
        for (attempt in 0 until ATTEMPTS) {
            if (attempt > 0) Thread.sleep(RETRY_PAUSE_MS)
            try {
                if (!file.exists()) return replaceWithNewKey()
                if (!wrapped.aliasExists()) {
                    setAside(nowMillis)
                    return replaceWithNewKey()
                }
                val working = wrapped.load()
                if (working != null) {
                    cached?.fill(0)
                    cached = working
                    return
                }
                return replaceWithNewKey() // the file went away since the check above
            } catch (e: WrappedKeyLostException) {
                failure = e
            } catch (e: java.security.GeneralSecurityException) {
                failure = e
            } catch (e: java.io.IOException) {
                failure = e
            }
        }
        throw PhotoKeyLostException("The photo key exists but cannot be unlocked", failure)
    }

    /**
     * This process already holds the working key (it decrypted with it), so it is never replaced.
     * If `photo.key` no longer unwraps to it (file gone, alias gone, damaged), the key is written
     * back, wrapped again (a missing alias is made), and any other file there is set aside first;
     * otherwise the next start would make a new key and every photo would become unreadable.
     *
     * @throws PhotoKeyLostException if it cannot be written back (nothing on disk changed then).
     */
    private fun keepCached(key: ByteArray, nowMillis: Long) {
        val onDisk = try {
            wrapped.load()
        } catch (_: Exception) {
            null
        }
        try {
            if (onDisk != null && onDisk.contentEquals(key)) return
            try {
                wrapped.save(key) { if (file.exists()) setAside(nowMillis) }
            } catch (e: Exception) {
                throw PhotoKeyLostException("The photo key could not be written back", e)
            }
        } finally {
            onDisk?.fill(0)
        }
    }

    private fun setAside(nowMillis: Long) {
        var target = File(file.parentFile, "${file.name}.lost-$nowMillis")
        var n = 1
        while (target.exists()) target = File(file.parentFile, "${file.name}.lost-$nowMillis-${n++}")
        check(file.renameTo(target)) { "Could not set the photo key aside" }
    }

    private fun replaceWithNewKey() {
        cached?.fill(0)
        cached = null
        cached = try {
            wrapped.create()
        } catch (e: WrappedKeyLostException) {
            throw PhotoKeyLostException(e.message.orEmpty(), e.cause)
        }
    }

    companion object {
        const val KEY_ALIAS = "lattice_photo_wrap"
        private const val KEY_FILE_NAME = "photo.key"
        private const val ATTEMPTS = 3
        private const val RETRY_PAUSE_MS = 100L

        /** `noBackupFilesDir/photo.key`. */
        fun keyFile(context: Context): File = File(context.applicationContext.noBackupFilesDir, KEY_FILE_NAME)

        /** For the key-lost "Start fresh" recovery only; see [WrappedKeyFile.dropAliasIfUnusable]. */
        fun dropWrappingKeyIfUnusable() = WrappedKeyFile.dropAliasIfUnusable(KEY_ALIAS)
    }
}

/** The photo key cannot be recovered; the photo files are left untouched. */
class PhotoKeyLostException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

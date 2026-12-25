package com.lattice.core.data.photos

import android.content.Context
import com.lattice.core.data.db.WrappedKeyFile
import com.lattice.core.data.db.WrappedKeyLostException
import java.io.File

/**
 * The photo key: 32 random bytes wrapped by Keystore AES-GCM alias `lattice_photo_wrap`, in
 * `noBackupFilesDir/photo.key`. Created on first use. A file that exists but cannot be unwrapped
 * throws [PhotoKeyLostException]; [bytes] never makes a new key over it. [bytes] and
 * [replaceUnusable] first finish an interrupted write (a complete `photo.key.tmp`), which can
 * replace a missing or broken `photo.key` with the key it held. Only [replaceUnusable] makes a
 * new key over an existing file, and only when its Keystore alias is gone.
 * [bytes] returns a fresh copy each call (the cipher zeroes it). The key is never logged.
 */
class PhotoKeyStore internal constructor(
    context: Context,
    private val file: File,
    private val alias: String,
    keyLookup: ((String) -> java.security.Key?)? = null,
    move: (File, File) -> Boolean,
) : PhotoKey {
    constructor(context: Context, file: File = keyFile(context), alias: String = KEY_ALIAS) :
        this(context, file, alias, move = { from, to -> from.renameTo(to) })

    private val wrapped = if (keyLookup == null) {
        WrappedKeyFile(file, alias, move = move, recoverTmp = true)
    } else {
        WrappedKeyFile(file, alias, move = move, recoverTmp = true, keyLookup = keyLookup)
    }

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
     * For a zip import, before it stages photos. A key this process holds is never replaced
     * ([keepCached]: it is written back only if its file is definitely lost, never after a
     * possibly transient Keystore failure). Otherwise the key is
     * replaced ONLY when it is definitely gone: `photo.key` is missing (a key is made), or the
     * Keystore alias does not exist (the file can never be unwrapped again: it is copied to
     * `photo.key.lost-<nowMillis>` and then atomically replaced by a new key). A key that works
     * is kept.
     *
     * Every write goes through `photo.key.tmp` and an atomic rename; `photo.key` is never moved
     * away first, and a complete `.tmp` left by an interrupted write is finished on the next load
     * instead of a new key being made. A `.lost-` copy is skipped when one with the same bytes
     * already exists, so repeated hiccups do not pile them up.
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
                // An interrupted write (a complete .tmp) is finished first, exactly as bytes()
                // would: a missing photo.key must not be read as "make a new key" while it exists.
                wrapped.finishInterruptedWrite()?.let { recovered ->
                    cached?.fill(0)
                    cached = recovered
                    return
                }
                if (!file.exists()) return replaceWithNewKey()
                if (!wrapped.aliasExists()) {
                    // The old file is copied aside, never moved: photo.key is replaced atomically.
                    return replaceWithNewKey { wrapped.copyAside(nowMillis) }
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
        throw PhotoKeyLostException("The photo key cannot be unlocked or made right now", failure)
    }

    /**
     * This process already holds the working key (it decrypted with it), so it is never replaced.
     * If `photo.key` definitely no longer unwraps to it (the file is gone, its Keystore alias is
     * gone, it is corrupt or fails its GCM check, or it holds another key), the key is written
     * back, wrapped again (a missing alias is made), after the file there is copied to
     * `photo.key.lost-<nowMillis>`; otherwise the next start would make a new key and every photo
     * would become unreadable. `photo.key` stays in place until the atomic rename.
     *
     * A failure that may be transient (the Keystore cannot be read or loaded, or its key cannot be
     * used right now) is tried [ATTEMPTS] times like the rest of [replaceUnusable] and then thrown,
     * with nothing written.
     *
     * @throws PhotoKeyLostException if the file cannot be checked or the key cannot be written
     * back (nothing on disk changed then).
     */
    private fun keepCached(key: ByteArray, nowMillis: Long) {
        var failure: Throwable? = null
        for (attempt in 0 until ATTEMPTS) {
            if (attempt > 0) Thread.sleep(RETRY_PAUSE_MS)
            val onDisk = try {
                wrapped.load() // null: the file is missing
            } catch (e: WrappedKeyLostException) {
                if (!e.broken) {
                    failure = e
                    continue
                }
                null // corrupt, alias gone or fails its GCM check: definitely lost
            } catch (e: java.security.GeneralSecurityException) {
                failure = e
                continue
            } catch (e: java.io.IOException) {
                failure = e
                continue
            }
            try {
                if (onDisk != null && onDisk.contentEquals(key)) return
                try {
                    // Copy, never move, the old file: until the atomic rename, photo.key stays in place.
                    wrapped.save(key) { wrapped.copyAside(nowMillis) }
                } catch (e: Exception) {
                    throw PhotoKeyLostException("The photo key could not be written back", e)
                }
                return
            } finally {
                onDisk?.fill(0)
            }
        }
        throw PhotoKeyLostException("The photo key can't be checked right now", failure)
    }

    /**
     * Makes and caches a new key. A failure is thrown as is, so [replaceUnusable] retries it
     * (a Keystore hiccup while making the key) and translates it only after the last attempt.
     */
    private fun replaceWithNewKey(beforeReplace: () -> Unit = {}) {
        val key = wrapped.create(beforeReplace)
        cached?.fill(0)
        cached = key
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

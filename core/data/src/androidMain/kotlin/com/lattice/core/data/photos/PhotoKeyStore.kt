package com.lattice.core.data.photos

import android.content.Context
import com.lattice.core.data.db.WrappedKeyFile
import com.lattice.core.data.db.WrappedKeyLostException
import java.io.File

/**
 * The photo key: 32 random bytes wrapped by Keystore AES-GCM alias `lattice_photo_wrap`, in
 * `noBackupFilesDir/photo.key`. Created on first use. A file that exists but cannot be unwrapped
 * throws [PhotoKeyLostException] and is never replaced here; only [replaceUnusable] does that.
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
     * For import after a lost key. Does nothing if the key still works (the failure was transient).
     * Otherwise sets the unreadable `photo.key` aside as `photo.key.lost-<nowMillis>` (never
     * overwritten or deleted), drops the Keystore alias only if it is unusable, and makes a new key.
     * Photos encrypted with the old key stay unreadable.
     *
     * @param nowMillis from the app's `AppClock`.
     * @throws PhotoKeyLostException if the Keystore cannot make the new key.
     */
    @Synchronized
    fun replaceUnusable(nowMillis: Long) {
        try {
            val working = wrapped.load()
            if (working != null) {
                cached?.fill(0)
                cached = working
                return
            }
        } catch (_: WrappedKeyLostException) {
            // fall through: the key is unusable
        }
        cached?.fill(0)
        cached = null
        if (file.exists()) {
            var target = File(file.parentFile, "${file.name}.lost-$nowMillis")
            var n = 1
            while (target.exists()) target = File(file.parentFile, "${file.name}.lost-$nowMillis-${n++}")
            check(file.renameTo(target)) { "Could not set the photo key aside" }
        }
        wrapped.dropAliasIfUnusable()
        cached = try {
            wrapped.create()
        } catch (e: WrappedKeyLostException) {
            throw PhotoKeyLostException(e.message.orEmpty(), e.cause)
        }
    }

    companion object {
        const val KEY_ALIAS = "lattice_photo_wrap"
        private const val KEY_FILE_NAME = "photo.key"

        /** `noBackupFilesDir/photo.key`. */
        fun keyFile(context: Context): File = File(context.applicationContext.noBackupFilesDir, KEY_FILE_NAME)

        /** For the key-lost "Start fresh" recovery only; see [WrappedKeyFile.dropAliasIfUnusable]. */
        fun dropWrappingKeyIfUnusable() = WrappedKeyFile.dropAliasIfUnusable(KEY_ALIAS)
    }
}

/** The photo key cannot be recovered; the photo files are left untouched. */
class PhotoKeyLostException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

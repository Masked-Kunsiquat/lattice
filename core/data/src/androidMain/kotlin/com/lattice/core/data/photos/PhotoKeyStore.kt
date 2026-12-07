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
    file: File = keyFile(context),
    private val alias: String = KEY_ALIAS,
) : PhotoKey {
    private val wrapped = WrappedKeyFile(file, alias)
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
     * Makes a new key when the old one is unusable (import after a lost key): drops the Keystore
     * alias if it cannot work, then overwrites the unreadable `photo.key`. Photos encrypted with
     * the old key stay unreadable.
     */
    @Synchronized
    fun replaceUnusable() {
        cached?.fill(0)
        cached = null
        wrapped.dropAliasIfUnusable()
        cached = wrapped.create()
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

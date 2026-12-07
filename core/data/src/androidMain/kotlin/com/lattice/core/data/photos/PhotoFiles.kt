package com.lattice.core.data.photos

import com.lattice.core.data.time.AppClock
import java.io.File

/** The files under `root/photos`: `<name>.img` and `<name>.thumb`, each one encrypted blob. */
class PhotoFiles(root: File, private val clock: AppClock) {
    val dir: File = File(root, "photos")

    /** The file name (also the cipher's AAD) of [variant] of photo [name]. */
    fun fileName(name: String, variant: PhotoVariant): String =
        name + if (variant == PhotoVariant.FULL) ".img" else ".thumb"

    /** Writes [blob] to a `.tmp` file in [dir], then renames it into place. */
    fun write(dir: File, name: String, variant: PhotoVariant, blob: ByteArray) {
        dir.mkdirs()
        val target = File(dir, fileName(name, variant))
        val tmp = File(dir, target.name + TMP)
        try {
            tmp.writeBytes(blob)
            if (!tmp.renameTo(target)) throw java.io.IOException("Could not move a photo file into place")
        } finally {
            tmp.delete()
        }
    }

    fun readBlob(name: String, variant: PhotoVariant): ByteArray? =
        try {
            File(dir, fileName(name, variant)).takeIf { it.isFile }?.readBytes()
        } catch (e: java.io.IOException) {
            null
        }

    fun delete(names: Collection<String>) {
        for (name in names) {
            for (variant in PhotoVariant.entries) File(dir, fileName(name, variant)).delete()
        }
    }

    /**
     * Deletes photo files whose name no row references and that are older than 24 h, and stray
     * `.tmp` files older than 24 h. Younger files may belong to a photo that is still being saved.
     */
    fun sweep(referenced: Set<String>) {
        val cutoff = clock.now().toEpochMilliseconds() - MAX_AGE_MS
        val all = dir.listFiles() ?: return
        for (file in all) {
            if (!file.isFile || file.lastModified() >= cutoff) continue
            val n = file.name
            val strayTmp = n.endsWith(TMP)
            val base = n.substringBefore('.')
            if (strayTmp || base !in referenced) file.delete()
        }
    }

    private companion object {
        const val TMP = ".tmp"
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
    }
}

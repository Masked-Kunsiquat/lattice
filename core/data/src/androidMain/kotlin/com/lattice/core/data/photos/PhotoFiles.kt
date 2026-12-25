package com.lattice.core.data.photos

import com.lattice.core.data.time.AppClock
import java.io.File
import java.io.FileOutputStream

/** The files under `root/photos`: `<name>.img` and `<name>.thumb`, each one encrypted blob. */
class PhotoFiles(val root: File, private val clock: AppClock) {
    val dir: File = File(root, "photos")

    /** The file name (also the cipher's AAD) of [variant] of photo [name]. */
    fun fileName(name: String, variant: PhotoVariant): String =
        name + if (variant == PhotoVariant.FULL) ".img" else ".thumb"

    /** Writes [blob] to a `.tmp` file in [dir], then renames it into place. */
    fun write(dir: File, name: String, variant: PhotoVariant, blob: ByteArray) {
        require(isPhotoName(name)) { "Not a photo name" }
        dir.mkdirs()
        val target = File(dir, fileName(name, variant))
        val tmp = File(dir, target.name + TMP)
        try {
            FileOutputStream(tmp).use {
                it.write(blob)
                it.fd.sync()
            }
            if (!tmp.renameTo(target)) throw java.io.IOException("Could not move a photo file into place")
        } finally {
            tmp.delete()
        }
    }

    fun readBlob(name: String, variant: PhotoVariant): ByteArray? =
        if (!isPhotoName(name)) {
            null
        } else {
            try {
                File(dir, fileName(name, variant)).takeIf { it.isFile }?.readBytes()
            } catch (e: java.io.IOException) {
                null
            }
        }

    /** True when either file of photo [name] is in [dir]. */
    fun exists(name: String): Boolean =
        isPhotoName(name) && PhotoVariant.entries.any { File(dir, fileName(name, it)).isFile }

    fun delete(names: Collection<String>) {
        for (name in names) {
            if (!isPhotoName(name)) continue
            for (variant in PhotoVariant.entries) File(dir, fileName(name, variant)).delete()
        }
    }

    /**
     * Deletes photo files whose name no row references and that are older than 24 h, and stray
     * `.tmp` files older than 24 h. Decided per photo (base name): if any file of a photo is
     * younger, none of its files is deleted, since it may belong to a photo that is still being
     * saved (a photo's `.img` and `.thumb` can carry different times).
     */
    fun sweep(referenced: Set<String>) {
        val cutoff = clock.now().toEpochMilliseconds() - SWEEP_GRACE_MS
        val all = dir.listFiles() ?: return
        val recent = all.filter { it.isFile && it.lastModified() >= cutoff }.mapTo(HashSet()) { it.name.substringBefore('.') }
        for (file in all) {
            if (!file.isFile || file.lastModified() >= cutoff) continue
            val n = file.name
            val base = n.substringBefore('.')
            if (n.endsWith(TMP)) {
                file.delete()
            } else if (base !in referenced && base !in recent) {
                file.delete()
            }
        }
    }

    companion object {
        /** A file younger than this may belong to a photo that is still being saved (24 h). */
        const val SWEEP_GRACE_MS = 24L * 60 * 60 * 1000
        private val UUID_NAME = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        private fun isPhotoName(name: String) = UUID_NAME.matches(name)
        private const val TMP = ".tmp"
    }
}

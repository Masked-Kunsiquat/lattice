package com.lattice.backup

import com.lattice.features.settings.ReadableDeleted
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

/** Deleting the backups from before encryption (#195): only those, and never the only backup. */
class ReadableBackupsTest {
    private val old = listOf("lattice-backup-2026-12-23.zip", "lattice-backup-2026-12-24.zip", "lattice-backup-2026-01-05.json")
    private val encrypted = "lattice-backup-2026-12-25-encrypted.zip"
    private val others = listOf(
        "lattice-export-2026-12-24.zip",
        "lattice-backup-2026-12-24 (1).zip",
        "lattice-backup-2026-12-24.zip.tmp",
        "my-lattice-backup-2026-12-24.zip",
        "photo.jpg",
    )

    private class Folder(names: List<String>, private val stuck: Set<String> = emptySet()) : BackupFolder<String> {
        val names = names.toMutableList()

        override fun list() = names.map { BackupFolder.Item(it, it) }

        override fun create(name: String, mime: String) = error("not used")

        override fun read(file: String) = ByteArrayInputStream(ByteArray(0))

        override fun write(file: String) = ByteArrayOutputStream()

        override fun rename(file: String, name: String) = error("not used")

        override fun delete(file: String) {
            if (file in stuck) throw IOException("no")
            names -= file
        }
    }

    @Test fun onlyLatticesOwnReadableBackupsGo() {
        val folder = Folder(old + encrypted + others)
        assertEquals(3, folder.countReadable())
        assertEquals(ReadableDeleted(deleted = 3, left = 0), folder.deleteReadable())
        assertEquals(listOf(encrypted) + others, folder.names)
    }

    /** The encrypted one was moved away by hand: the readable ones may be all there is. */
    @Test fun withoutAnEncryptedOneNothingIsTouched() {
        val folder = Folder(old + others)
        assertEquals(0, folder.countReadable())
        assertEquals(ReadableDeleted(0, 0), folder.deleteReadable())
        assertEquals(old + others, folder.names)
    }

    @Test fun oneThatWontGoIsCountedAndTheRestStillGo() {
        val folder = Folder(old + encrypted, stuck = setOf(old.first()))
        assertEquals(ReadableDeleted(deleted = 2, left = 1), folder.deleteReadable())
        assertEquals(listOf(old.first(), encrypted), folder.names)
    }
}

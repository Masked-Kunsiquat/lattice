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

    /** A file is its place in [all]: two may share a name, as in Google Drive. */
    private class Folder(private val all: List<String>, private val stuck: Set<String> = emptySet()) : BackupFolder<Int> {
        private val files = all.indices.toMutableList()
        val names get() = files.map(all::get)

        override fun list() = files.map { BackupFolder.Item(it, all[it]) }

        override fun create(name: String, mime: String) = error("not used")

        override fun read(file: Int) = ByteArrayInputStream(ByteArray(0))

        override fun write(file: Int) = ByteArrayOutputStream()

        override fun rename(file: Int, name: String) = error("not used")

        override fun delete(file: Int) {
            if (all[file] in stuck) throw IOException("no")
            files.remove(file)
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

    @Test fun twoWithOneNameAreTwo() {
        val folder = Folder(listOf(old.first(), old.first(), encrypted))
        assertEquals(2, folder.countReadable())
        assertEquals(ReadableDeleted(deleted = 2, left = 0), folder.deleteReadable())
    }

    @Test fun oneThatWontGoIsCountedAndTheRestStillGo() {
        val folder = Folder(old + encrypted, stuck = setOf(old.first()))
        assertEquals(ReadableDeleted(deleted = 2, left = 1), folder.deleteReadable())
        assertEquals(listOf(old.first(), encrypted), folder.names)
    }
}

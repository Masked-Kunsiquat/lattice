package com.lattice.recovery

import java.io.File
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LostDatabaseRecoveryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = 1_796_400_000_000L
    private var keyDropped = 0
    private val recovery = LostDatabaseRecovery(dropUnusableWrappingKey = { keyDropped++ })

    private fun dirs(): Pair<File, File> {
        val databases = tmp.newFolder("databases")
        val noBackup = tmp.newFolder("no_backup")
        return File(databases, "lattice.db") to File(noBackup, "db.key")
    }

    private fun photoDir(db: File) = File(db.parentFile!!.parentFile, "photos")
    private fun photoKey(db: File) = File(db.parentFile!!.parentFile, "no_backup/photo.key")

    @Test fun startFreshSetsPhotosAside() {
        val (db, key) = dirs()
        db.writeText("journal")
        key.writeText("k")
        val dir = photoDir(db).also { it.mkdirs() }
        File(dir, "a.img").writeText("enc")
        photoKey(db).writeText("pk")
        val order = mutableListOf<String>()
        val recording = LostDatabaseRecovery(
            dropUnusableWrappingKey = {},
            rename = { from, to ->
                order += from.name
                from.renameTo(to)
            },
        )

        recording.startFresh(db, key, now, dir, photoKey(db))

        assertEquals(listOf("photos", "photo.key", "lattice.db", "db.key"), order)
        assertFalse(dir.exists())
        assertFalse(photoKey(db).exists())
        assertEquals("enc", File(dir.parentFile, "photos.lost-$now/a.img").readText())
        assertEquals("pk", File(photoKey(db).parentFile, "photo.key.lost-$now").readText())
    }

    @Test fun copyIsMovedAsideToo() {
        val (db, key) = dirs()
        db.writeText("journal")
        key.writeText("k")
        File(db.path + ".pre-rawkey").writeText("old journal")
        File(db.path + ".pre-rawkey.tmp").writeText("half")
        File(db.path + ".unopenable").writeText("damaged")
        val order = mutableListOf<String>()
        val recording = LostDatabaseRecovery(
            dropUnusableWrappingKey = {},
            rename = { from, to ->
                order += from.name
                from.renameTo(to)
            },
        )

        recording.startFresh(db, key, now, photoDir(db), photoKey(db))

        // Before the database itself, so an interruption never leaves a copy beside a fresh journal.
        assertEquals(listOf("lattice.db.pre-rawkey.tmp", "lattice.db.pre-rawkey", "lattice.db.unopenable", "lattice.db", "db.key"), order)
        assertEquals("old journal", File(db.parentFile, "lattice.db.pre-rawkey.lost-$now").readText())
    }

    @Test fun startFreshSetsEveryImportLeftoverAside() {
        val (db, key) = dirs()
        db.writeText("journal")
        key.writeText("k")
        val files = photoDir(db).parentFile
        val dir = photoDir(db).also { it.mkdirs() }
        File(dir, "a.img").writeText("live")
        val leftovers = listOf("photos-import-5", "photos-import-6-1", "photos-old", "photos-old.discard", "photos-import-7.discard")
        leftovers.forEach { name ->
            File(files, name).mkdirs()
            File(files, "$name/x.img").writeText(name)
        }
        File(files, "photos-swap").writeText("photos-import-5")
        File(files, "photos-swap.tmp").writeText("t")
        File(files, "photos-old.lost-$now").mkdirs() // an earlier archive: never overwritten, never moved again
        File(files, "unrelated").mkdirs()
        photoKey(db).writeText("pk")
        val order = mutableListOf<String>()
        val recording = LostDatabaseRecovery(
            dropUnusableWrappingKey = {},
            rename = { from, to ->
                order += from.name
                from.renameTo(to)
            },
        )

        recording.startFresh(db, key, now, dir, photoKey(db))

        // photos first, then the leftovers, the marker after the folders it names, then the keys and database.
        assertEquals("photos", order.first())
        assertEquals(leftovers.sorted(), order.subList(1, 1 + leftovers.size).sorted())
        assertEquals(listOf("photos-swap", "photos-swap.tmp", "photo.key", "lattice.db", "db.key"), order.drop(1 + leftovers.size))
        leftovers.forEach { name ->
            assertFalse(File(files, name).exists())
            val target = if (name == "photos-old") "photos-old.lost-$now-1" else "$name.lost-$now"
            assertEquals(name, File(files, "$target/x.img").readText())
        }
        assertEquals("photos-import-5", File(files, "photos-swap.lost-$now").readText())
        assertTrue(File(files, "photos-old.lost-$now").isDirectory)
        assertTrue(File(files, "unrelated").isDirectory)
    }

    @Test fun aFailedPhotosRenameThrowsAndDeletesNothing() {
        val (db, key) = dirs()
        db.writeText("journal")
        key.writeText("k")
        val dir = photoDir(db).also { it.mkdirs() }
        File(dir, "a.img").writeText("enc")
        val failing = LostDatabaseRecovery(
            dropUnusableWrappingKey = { keyDropped++ },
            rename = { from, to -> from.name != "photos" && from.renameTo(to) },
        )

        try {
            failing.startFresh(db, key, now, dir, photoKey(db))
            fail("expected IOException")
        } catch (_: IOException) {
        }

        assertEquals("enc", File(dir, "a.img").readText())
        assertEquals("journal", db.readText())
        assertEquals("k", key.readText())
        assertEquals(0, keyDropped)
    }

    @Test fun missingPhotosAreSkipped() {
        val (db, key) = dirs()
        key.writeText("k")
        assertEquals(listOf("db.key.lost-$now"), recovery.startFresh(db, key, now, photoDir(db), photoKey(db)).map { it.name })
    }

    @Test fun renamesEveryDatabaseFileAndNeverDeletesThem() {
        val (db, key) = dirs()
        val names = listOf("lattice.db", "lattice.db-wal", "lattice.db-shm", "lattice.db-journal")
        names.forEach { File(db.parentFile, it).writeText("data:$it") }
        key.writeText("k")
        File(key.path + ".tmp").writeText("t")

        recovery.startFresh(db, key, now, photoDir(db), photoKey(db))

        names.forEach { name ->
            assertFalse(File(db.parentFile, name).exists())
            assertEquals("data:$name", File(db.parentFile, "$name.lost-$now").readText())
        }
        assertEquals(names.map { "$it.lost-$now" }.sorted(), db.parentFile!!.list()!!.sorted())
        assertEquals(1, keyDropped)
    }

    @Test fun theDatabaseIsRenamedLast() {
        val (db, key) = dirs()
        listOf("lattice.db", "lattice.db-wal", "lattice.db-shm", "lattice.db-journal")
            .forEach { File(db.parentFile, it).writeText(it) }
        val order = mutableListOf<String>()
        val recording = LostDatabaseRecovery(
            dropUnusableWrappingKey = {},
            rename = { from, to ->
                order += from.name
                from.renameTo(to)
            },
        )

        recording.startFresh(db, key, now, photoDir(db), photoKey(db))

        assertEquals("lattice.db", order.filter { it.startsWith("lattice.db") }.last())
    }

    @Test fun aFailedDatabaseRenameKeepsTheDatabaseAndTheKey() {
        val (db, key) = dirs()
        db.writeText("journal")
        File(db.path + "-wal").writeText("wal")
        key.writeText("k")
        val failing = LostDatabaseRecovery(
            dropUnusableWrappingKey = { keyDropped++ },
            rename = { from, to -> from.name != "lattice.db" && from.renameTo(to) },
        )

        try {
            failing.startFresh(db, key, now, photoDir(db), photoKey(db))
            fail("expected IOException")
        } catch (_: IOException) {
        }

        assertEquals("journal", db.readText())
        assertEquals("k", key.readText())
        assertEquals(0, keyDropped)
    }

    @Test fun theKeyFileIsMovedAsideNotDeleted() {
        val (db, key) = dirs()
        db.writeText("journal")
        key.writeText("k")
        File(key.path + ".tmp").writeText("t")

        recovery.startFresh(db, key, now, photoDir(db), photoKey(db))

        assertFalse(key.exists())
        assertFalse(File(key.path + ".tmp").exists())
        assertEquals("k", File(key.parentFile, "db.key.lost-$now").readText())
        assertEquals("t", File(key.parentFile, "db.key.tmp.lost-$now").readText())
    }

    @Test fun missingSidecarsAreSkipped() {
        val (db, key) = dirs()
        db.writeBytes(byteArrayOf(1, 2, 3))
        File(db.path + "-wal").writeText("wal")

        val moved = recovery.startFresh(db, key, now, photoDir(db), photoKey(db))

        assertEquals(
            listOf("lattice.db-wal.lost-$now", "lattice.db.lost-$now"),
            moved.map { it.name },
        )
        assertArrayEquals(byteArrayOf(1, 2, 3), File(db.parentFile, "lattice.db.lost-$now").readBytes())
        assertEquals(1, keyDropped)
    }

    @Test fun anExistingLostFileIsNeverOverwritten() {
        val (db, key) = dirs()
        File(db.parentFile, "lattice.db.lost-$now").writeText("earlier")
        db.writeText("now")

        val moved = recovery.startFresh(db, key, now, photoDir(db), photoKey(db))

        assertEquals("earlier", File(db.parentFile, "lattice.db.lost-$now").readText())
        assertEquals("now", moved.single().readText())
        assertEquals("lattice.db.lost-$now-1", moved.single().name)
    }

    @Test fun nothingToMoveStillSetsTheKeyAside() {
        val (db, key) = dirs()
        key.writeText("k")
        assertEquals(listOf("db.key.lost-$now"), recovery.startFresh(db, key, now, photoDir(db), photoKey(db)).map { it.name })
        assertFalse(key.exists())
        assertEquals(1, keyDropped)
    }
}

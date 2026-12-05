package com.lattice.recovery

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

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

    @Test fun renamesEveryDatabaseFileAndNeverDeletesThem() {
        val (db, key) = dirs()
        val names = listOf("lattice.db", "lattice.db-wal", "lattice.db-shm", "lattice.db-journal")
        names.forEach { File(db.parentFile, it).writeText("data:$it") }
        key.writeText("k")
        File(key.path + ".tmp").writeText("t")

        recovery.startFresh(db, key, now)

        names.forEach { name ->
            assertFalse(File(db.parentFile, name).exists())
            assertEquals("data:$name", File(db.parentFile, "$name.lost-$now").readText())
        }
        assertEquals(names.map { "$it.lost-$now" }.sorted(), db.parentFile.list()!!.sorted())
        assertEquals(1, keyDropped)
    }

    @Test fun theDatabaseIsRenamedLast() {
        val (db, key) = dirs()
        listOf("lattice.db", "lattice.db-wal", "lattice.db-shm", "lattice.db-journal")
            .forEach { File(db.parentFile, it).writeText(it) }
        val order = mutableListOf<String>()
        val recording = LostDatabaseRecovery(
            dropUnusableWrappingKey = {},
            rename = { from, to -> order += from.name; from.renameTo(to) },
        )

        recording.startFresh(db, key, now)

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
            failing.startFresh(db, key, now)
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

        recovery.startFresh(db, key, now)

        assertFalse(key.exists())
        assertFalse(File(key.path + ".tmp").exists())
        assertEquals("k", File(key.parentFile, "db.key.lost-$now").readText())
        assertEquals("t", File(key.parentFile, "db.key.tmp.lost-$now").readText())
    }

    @Test fun missingSidecarsAreSkipped() {
        val (db, key) = dirs()
        db.writeBytes(byteArrayOf(1, 2, 3))
        File(db.path + "-wal").writeText("wal")

        val moved = recovery.startFresh(db, key, now)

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

        val moved = recovery.startFresh(db, key, now)

        assertEquals("earlier", File(db.parentFile, "lattice.db.lost-$now").readText())
        assertEquals("now", moved.single().readText())
        assertEquals("lattice.db.lost-$now-1", moved.single().name)
    }

    @Test fun nothingToMoveStillSetsTheKeyAside() {
        val (db, key) = dirs()
        key.writeText("k")
        assertEquals(listOf("db.key.lost-$now"), recovery.startFresh(db, key, now).map { it.name })
        assertFalse(key.exists())
        assertEquals(1, keyDropped)
    }
}

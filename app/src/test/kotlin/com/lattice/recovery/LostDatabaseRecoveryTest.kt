package com.lattice.recovery

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LostDatabaseRecoveryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = 1_796_400_000_000L
    private var aliasDeleted = 0
    private val recovery = LostDatabaseRecovery(deleteWrappingKey = { aliasDeleted++ })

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

        val moved = recovery.startFresh(db, key, now)

        assertEquals(names.map { "$it.lost-$now" }, moved.map { it.name })
        moved.zip(names).forEach { (file, original) ->
            assertTrue(file.exists())
            assertEquals("data:$original", file.readText())
        }
        names.forEach { assertFalse(File(db.parentFile, it).exists()) }
        assertEquals(names.map { "$it.lost-$now" }.sorted(), db.parentFile.list()!!.sorted())
        assertFalse(key.exists())
        assertFalse(File(key.path + ".tmp").exists())
        assertEquals(1, aliasDeleted)
    }

    @Test fun missingSidecarsAreSkipped() {
        val (db, key) = dirs()
        db.writeBytes(byteArrayOf(1, 2, 3))
        File(db.path + "-wal").writeText("wal")

        val moved = recovery.startFresh(db, key, now)

        assertEquals(listOf("lattice.db.lost-$now", "lattice.db-wal.lost-$now"), moved.map { it.name })
        assertArrayEquals(byteArrayOf(1, 2, 3), moved[0].readBytes())
        assertEquals(1, aliasDeleted)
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

    @Test fun nothingToMoveStillDropsTheKey() {
        val (db, key) = dirs()
        key.writeText("k")
        assertTrue(recovery.startFresh(db, key, now).isEmpty())
        assertFalse(key.exists())
        assertEquals(1, aliasDeleted)
    }
}

package com.lattice.core.data.db

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.security.SecureRandom
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.After
import org.junit.Before
import org.junit.Test

class RawKeyMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir = File(context.cacheDir, "raw-key-test")
    private val file = File(dir, "probe.db")
    private val copy = File(dir, "probe.db$PRE_RAW_KEY_SUFFIX")
    private val tmpCopy = File(dir, "probe.db$PRE_RAW_KEY_SUFFIX.tmp")
    private val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
    private val rows = listOf("one", "two", "three")

    @Before fun setUp() {
        System.loadLibrary("sqlcipher")
        dir.deleteRecursively()
        dir.mkdirs()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun open(password: ByteArray): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.path, password.copyOf(), null, SQLiteDatabase.OPEN_READWRITE, null, null)

    /** A database keyed the old way: the 32 bytes as a passphrase. */
    private fun createLegacy(values: List<String> = rows) {
        SQLiteDatabase.openOrCreateDatabase(file, key.copyOf(), null, null, null).use { db ->
            db.execSQL("CREATE TABLE t(x TEXT)")
            values.forEach { db.execSQL("INSERT INTO t(x) VALUES (?)", arrayOf(it)) }
        }
    }

    private fun SQLiteDatabase.values(): List<String> =
        query("SELECT x FROM t ORDER BY rowid").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun opensWith(password: ByteArray): Boolean = runCatching { open(password).use { it.values() } }.isSuccess

    @Test fun legacyFileMigratesAndKeepsEveryRow() {
        createLegacy()
        RawKeyMigration.ensure(file, key)
        assertEquals(rows, open(rawKeyLiteral(key)).use { it.values() })
        assertFalse(opensWith(key))
        assertFalse(copy.exists())
        assertFalse(tmpCopy.exists())
    }

    @Test fun aMigratedFileIsLeftAlone() {
        createLegacy()
        RawKeyMigration.ensure(file, key)
        val before = file.readBytes()
        RawKeyMigration.ensure(file, key)
        assertContentEquals(before, file.readBytes())
        assertFalse(copy.exists())
    }

    @Test fun noFileDoesNothing() {
        RawKeyMigration.ensure(file, key)
        assertFalse(file.exists())
        assertFalse(copy.exists())
    }

    @Test fun wrongKeyStillReportsNotADatabase() {
        createLegacy()
        val before = file.readBytes()
        val other = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val e = assertFailsWith<Exception> { RawKeyMigration.ensure(file, other) }
        assertTrue(generateSequence<Throwable>(e) { it.cause }.any { it.message?.contains("file is not a database", ignoreCase = true) == true }, e.toString())
        assertContentEquals(before, file.readBytes())
        assertFalse(copy.exists())
        assertFalse(tmpCopy.exists())
    }

    @Test fun rowsOnlyInTheWalSurvive() {
        createLegacy(emptyList())
        val wal = File(file.path + "-wal")
        val savedDb = File(dir, "saved.db")
        val savedWal = File(dir, "saved.db-wal")
        open(key).use { db ->
            db.query("PRAGMA journal_mode=WAL").use { it.moveToFirst() }
            db.query("PRAGMA wal_autocheckpoint=0").use { it.moveToFirst() }
            rows.forEach { db.execSQL("INSERT INTO t(x) VALUES (?)", arrayOf(it)) }
            // What a killed process leaves: the rows only in the WAL. Closing would checkpoint them.
            assertTrue(wal.length() > 0)
            file.copyTo(savedDb)
            wal.copyTo(savedWal)
        }
        savedDb.copyTo(file, overwrite = true)
        savedWal.copyTo(wal, overwrite = true)
        File(file.path + "-shm").delete()
        RawKeyMigration.ensure(file, key)
        assertEquals(rows, open(rawKeyLiteral(key)).use { it.values() })
    }

    @Test fun leftoverCopyOfAnOpenableFileIsDropped() {
        createLegacy()
        RawKeyMigration.ensure(file, key)
        copy.writeBytes(byteArrayOf(1, 2, 3))
        RawKeyMigration.ensure(file, key)
        assertFalse(copy.exists())
        assertEquals(rows, open(rawKeyLiteral(key)).use { it.values() })
    }

    @Test fun aCopyThatCannotBeDeletedStopsTheStart() {
        createLegacy()
        RawKeyMigration.ensure(file, key)
        val stale = byteArrayOf(1, 2, 3)
        copy.writeBytes(stale)
        val before = file.readBytes()
        // Held open, so the WAL's -shm exists and the check can open the file; only the delete fails.
        val held = SQLiteDatabase.openDatabase(file.path, rawKeyLiteral(key), null, SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING, null, null)
        held.query("SELECT 1").use { it.moveToFirst() }
        dir.setWritable(false, false)
        try {
            assertFailsWith<IllegalStateException> { RawKeyMigration.ensure(file, key) }
        } finally {
            dir.setWritable(true, false)
            held.close()
        }
        assertContentEquals(stale, copy.readBytes())
        assertContentEquals(before, file.readBytes())
    }

    @Test fun aHalfWrittenCopyIsIgnored() {
        createLegacy()
        tmpCopy.writeBytes(file.readBytes().copyOf(1024))
        RawKeyMigration.ensure(file, key)
        assertFalse(tmpCopy.exists())
        assertFalse(copy.exists())
        assertEquals(rows, open(rawKeyLiteral(key)).use { it.values() })
    }

    @Test fun leftoverCopyOfAFileThatWontOpenIsRestored() {
        createLegacy()
        file.copyTo(copy)
        file.writeBytes(ByteArray(8192) { 7 })
        RawKeyMigration.ensure(file, key)
        assertFalse(copy.exists())
        assertEquals(rows, open(rawKeyLiteral(key)).use { it.values() })
    }

    @Test fun aCheckThatCannotWriteIsNotAWrongKey() {
        createLegacy()
        RawKeyMigration.ensure(file, key)
        // A migrated journal as Room leaves it: write-ahead logging on, rows only in the WAL.
        val wal = File(file.path + "-wal")
        val shm = File(file.path + "-shm")
        val saved = listOf(file, wal, shm).map { File(dir, "saved-" + it.name) }
        SQLiteDatabase.openDatabase(file.path, rawKeyLiteral(key), null, SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING, null, null).use { db ->
            db.query("PRAGMA wal_autocheckpoint=0").use { it.moveToFirst() }
            db.execSQL("INSERT INTO t(x) VALUES ('four')")
            listOf(file, wal, shm).zip(saved).forEach { (from, to) -> from.copyTo(to) }
        }
        listOf(file, wal, shm).zip(saved).forEach { (to, from) -> from.copyTo(to, overwrite = true) }
        // Nothing can be created or deleted here (as with a full disk): the check must still pass.
        dir.setWritable(false, false)
        val password = try {
            RawKeyMigration.ensure(file, key)
        } finally {
            dir.setWritable(true, false)
        }
        assertContentEquals(rawKeyLiteral(key), password)
    }

    @Test fun anUnreadableFileIsNeitherRestoredNorCalledLost() {
        createLegacy()
        RawKeyMigration.ensure(file, key)
        copy.writeBytes(byteArrayOf(1, 2, 3))
        val before = file.readBytes()
        file.setReadable(false, false)
        try {
            val e = assertFailsWith<Exception> { RawKeyMigration.ensure(file, key) }
            assertFalse(
                generateSequence<Throwable>(e) {
                    it.cause
                }.any { it.message?.contains("file is not a database", ignoreCase = true) == true },
                e.toString(),
            )
        } finally {
            file.setReadable(true, false)
        }
        assertContentEquals(before, file.readBytes())
    }

    @Test fun aDamagedFileIsSetAsideWhenTheCopyIsRestored() {
        createLegacy()
        file.copyTo(copy)
        val damaged = ByteArray(8192) { 7 }
        file.writeBytes(damaged)
        File(file.path + "-journal").writeBytes(ByteArray(512) { 9 })
        RawKeyMigration.ensure(file, key)
        assertEquals(rows, open(rawKeyLiteral(key)).use { it.values() })
        assertContentEquals(damaged, File(dir, "probe.db$UNOPENABLE_SUFFIX").readBytes())
        assertFalse(File(file.path + "-journal").exists())
        assertFalse(copy.exists())
    }

    @Test fun aCopyIsRestoredWhenTheFileIsMissing() {
        createLegacy()
        file.renameTo(copy)
        RawKeyMigration.ensure(file, key)
        assertEquals(rows, open(rawKeyLiteral(key)).use { it.values() })
        assertFalse(copy.exists())
    }

    @Test fun aMigrationThatCannotFinishFallsBackToThePassphrase() {
        createLegacy()
        // The copy cannot be written (as when storage is full): its name is a folder that can't be emptied.
        File(tmpCopy, "blocker").also { it.parentFile!!.mkdirs() }.writeText("x")
        tmpCopy.setWritable(false, false)
        val password = try {
            RawKeyMigration.ensure(file, key)
        } finally {
            tmpCopy.setWritable(true, false)
        }
        assertContentEquals(key, password)
        assertEquals(rows, open(password).use { it.values() })
        assertFalse(copy.exists())
        // The next start, with room again, migrates.
        assertContentEquals(rawKeyLiteral(key), RawKeyMigration.ensure(file, key))
        assertEquals(rows, open(rawKeyLiteral(key)).use { it.values() })
    }

    @Test fun rawKeyOpensWithoutKeyDerivation() {
        createLegacy()
        fun timeOpen(password: ByteArray): Long {
            val s = System.nanoTime()
            open(password).use { it.values() }
            return (System.nanoTime() - s) / 1_000_000
        }
        val legacy = timeOpen(key)
        RawKeyMigration.ensure(file, key)
        val raw = timeOpen(rawKeyLiteral(key))
        Log.i("RawKeyMigration", "open with passphrase: $legacy ms, with raw key: $raw ms")
        assertTrue(raw < legacy, "raw $raw ms, legacy $legacy ms")
    }
}

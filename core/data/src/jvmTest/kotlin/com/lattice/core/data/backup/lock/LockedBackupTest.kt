package com.lattice.core.data.backup.lock

import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupProblem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

class LockedBackupTest {
    private val locks = quickLock.make(PASSWORD, CODE)
    private val key = quickLock.keyFor(locks, PASSWORD)

    /** Several 64 KB pieces and a bit. */
    private val inside = Random(7).nextBytes(300_000)
    private val file = locked(inside)

    private fun locked(bytes: ByteArray, by: BackupLocks = locks): ByteArray {
        val out = ByteArrayOutputStream()
        LockedBackup.write(out, by).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun open(file: ByteArray, key: BackupKey = this.key): ByteArray = open(ByteArrayInputStream(file), key)

    private fun open(input: InputStream, key: BackupKey = this.key): ByteArray = runBlocking { LockedBackup.read(input).open(key) { it.readBytes() } }

    private fun members(file: ByteArray): List<Pair<String, ByteArray>> = ZipInputStream(ByteArrayInputStream(file)).use { zip ->
        generateSequence { zip.nextEntry }.map { it.name to zip.readBytes() }.toList()
    }

    private fun zipOf(members: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        val written = HashSet<String>()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in members) {
                // Java refuses to write a name twice: it goes in as another and is renamed below.
                zip.putNextEntry(ZipEntry(if (written.add(name)) name else TWICE + name.drop(TWICE.length)))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val latin = out.toByteArray().toString(Charsets.ISO_8859_1)
        return members.map {
            it.first
        }.distinct().fold(latin) { file, name -> file.replace(TWICE + name.drop(TWICE.length), name) }.toByteArray(Charsets.ISO_8859_1)
    }

    private fun assertRefused(file: ByteArray, what: String, key: BackupKey = this.key) {
        val given = runCatching { open(file, key) }
        assertTrue(given.exceptionOrNull() is BackupFormatException, "$what gave $given")
    }

    /** The forger must forge: without this, "twice" could be refused for another reason. */
    @Test fun aNameCanBeWrittenTwice() = assertEquals(listOf("one.txt", "one.txt"), members(zipOf(List(2) { "one.txt" to ByteArray(1) })).map { it.first })

    @Test fun whatGoesInComesOut() {
        for (size in listOf(0, 1, 65_535, 65_536, 65_537, 131_072, 300_000)) {
            val bytes = Random(size).nextBytes(size)
            assertContentEquals(bytes, open(locked(bytes)), "$size bytes")
        }
    }

    @Test fun theMembersComeInOrderAndOnlyTheFirstCanBeRead() {
        val members = members(file)
        assertEquals(
            "lattice-encrypted-backup.txt key-password.age key-recovery-code.age backup.zip.age",
            members.joinToString(" ") { it.first },
        )
        assertEquals("lattice-encrypted-backup 1", members[0].second.decodeToString().lines().first())
        assertTrue(members.drop(1).all { it.second.decodeToString().startsWith("age-encryption.org/v1\n") })
    }

    /** The two locks in the file are what the password box is checked against. */
    @Test fun theFileCarriesItsOwnLocks() {
        val read = LockedBackup.read(ByteArrayInputStream(file))
        assertContentEquals(locks.password, read.password)
        assertContentEquals(locks.recoveryCode, read.recoveryCode)
    }

    @Test fun nothingOfTheInsideCanBeSeen() {
        val text = "Coffee with Sam at the lake".repeat(500).toByteArray()
        val seen = locked(text).toString(Charsets.ISO_8859_1)
        // Long enough that random bytes never spell them.
        for (words in listOf("Coffee with Sam", PASSWORD, CODE, "AGE-SECRET-KEY")) assertFalse(words in seen, words)
        // Not even that two backups are the same.
        assertFalse(members(locked(text))[3].second.contentEquals(members(locked(text))[3].second))
    }

    @Test fun aFileCutAnywhereIsRefused() {
        // Every length near the start and the end, where the members and the last piece are, and many between.
        val lengths = (0 until 1_200).toList() + (1_200 until file.size - 1_500 step 1_499) + (file.size - 1_500 until file.size)
        val whole = lengths.filter { runCatching { open(file.copyOf(it)) }.exceptionOrNull() !is BackupFormatException }
        // A zip's closing directory repeats what was already read and checked: only a cut inside it can be harmless.
        val directory = file.lastIndexOfDirectory()
        assertEquals(emptyList(), whole.filter { it < directory }, "opened although cut short")
        for (length in whole) assertContentEquals(inside, open(file.copyOf(length)))
    }

    /** Where the zip's closing directory starts: everything that matters comes before it. */
    private fun ByteArray.lastIndexOfDirectory(): Int = (0..size - 4).first {
        this[it] == 0x50.toByte() && this[it + 1] == 0x4b.toByte() &&
            this[it + 2] == 1.toByte() &&
            this[it + 3] == 2.toByte()
    }

    @Test fun aChangedBitNeverGivesSomethingElse() {
        val random = Random(11)
        val places = (0 until 700) + List(900) { random.nextInt(file.size) } + (file.size - 700 until file.size)
        for (at in places) {
            val changed = file.copyOf().also { it[at] = (it[at].toInt() xor (1 shl random.nextInt(8))).toByte() }
            // Refused, or a byte that carries nothing (a date in the zip): never other contents.
            val given = runCatching { open(changed) }
            if (given.isSuccess) {
                assertContentEquals(
                    inside,
                    given.getOrThrow(),
                    "byte $at",
                )
            } else {
                assertTrue(given.exceptionOrNull() is BackupFormatException, "byte $at gave ${given.exceptionOrNull()}")
            }
        }
    }

    @Test fun membersOfAnotherBackupDoNotFit() {
        val otherLocks = quickLock.make(PASSWORD, CODE)
        val mine = members(file)
        val other = members(locked(inside, otherLocks))
        val otherKey = quickLock.keyFor(otherLocks, PASSWORD)
        // The data of one with the locks of the other: the password opens the locks, and the key then doesn't fit.
        assertRefused(zipOf(other.take(3) + mine[3]), "another backup's locks", otherKey)
        assertRefused(zipOf(mine.take(3) + other[3]), "another backup's data")
        assertRefused(file, "another backup's key", otherKey)
    }

    @Test fun membersMissingRepeatedMovedOrAddedAreRefused() {
        val m = members(file)
        for (i in m.indices) {
            assertRefused(zipOf(m.filterIndexed { n, _ -> n != i }), "without ${m[i].first}")
            assertRefused(zipOf(m.take(i + 1) + m[i] + m.drop(i + 1)), "${m[i].first} twice")
            for (j in i + 1 until m.size) {
                assertRefused(
                    zipOf(
                        m.toMutableList().also {
                            it[i] = m[j]
                            it[j] = m[i]
                        },
                    ),
                    "$i and $j swapped",
                )
            }
        }
        assertRefused(zipOf(m + ("extra.txt" to ByteArray(3))), "an extra member")
        assertRefused(zipOf(listOf("extra.txt" to ByteArray(3)) + m), "an extra member first")
        assertRefused(zipOf(listOf(m[0].first to ByteArray(100_000)) + m.drop(1)), "a huge first member")
        assertRefused(zipOf(m.take(1) + (m[1].first to ByteArray(100_000)) + m.drop(2)), "a huge lock")
    }

    @Test fun aLaterFormatAsksForAnUpdate() {
        val m = members(file)
        val later = zipOf(listOf(m[0].first to "lattice-encrypted-backup 2\n".toByteArray()) + m.drop(1))
        val e = assertFailsWith<BackupFormatException> { open(later) }
        assertEquals(BackupProblem.NEWER_VERSION to 2, e.problem to e.version)
        for (line in listOf(
            "",
            "lattice-encrypted-backup",
            "lattice-encrypted-backup x",
            "lattice-encrypted-backup 0",
            "something 1",
            "lattice-encrypted-backup 1 1",
        )) {
            assertRefused(zipOf(listOf(m[0].first to line.toByteArray()) + m.drop(1)), "\"$line\"")
        }
    }

    /**
     * A reader that is content before the end (a zip's reader is) must not hide that the end is missing.
     * Much larger than what is decrypted ahead, so the end has not been reached when the reader stops.
     */
    @Test fun aReaderThatStopsEarlyStillFindsTheMissingEnd() = runBlocking {
        val large = locked(Random(2).nextBytes(3_000_000))
        repeat(5) { assertEquals(10, LockedBackup.read(ByteArrayInputStream(large)).open(key) { it.readNBytes(10).size }) }
        val m = members(large)
        val cut = zipOf(m.take(3) + (m[3].first to m[3].second.copyOf(m[3].second.size - 40_000)))
        val given = runCatching { LockedBackup.read(ByteArrayInputStream(cut)).open(key) { it.read(ByteArray(10)) } }
        assertTrue(given.exceptionOrNull() is BackupFormatException, "gave $given")
    }

    /** What the reader itself throws is its own, not "damaged". */
    @Test fun theReadersOwnErrorPassesThrough() = runBlocking {
        val e = assertFailsWith<IllegalStateException> { LockedBackup.read(ByteArrayInputStream(file)).open(key) { error("mine") } }
        assertEquals("mine", e.message)
    }

    /** Leaving the page is not an error about the file, even if the file was failing too. */
    @Test fun beingCancelledStaysBeingCancelled() = runBlocking {
        val m = members(file)
        val cut = zipOf(m.take(3) + (m[3].first to m[3].second.copyOf(1_000)))
        assertFailsWith<CancellationException> {
            LockedBackup.read(ByteArrayInputStream(cut)).open(key) {
                runCatching { it.readBytes() } // the file's failure is known by now
                throw CancellationException("left the page")
            }
        }
        Unit
    }

    /** The caller opened the file, so the caller closes it. */
    @Test fun theFileIsLeftOpen() {
        var closed = false
        val input = object : ByteArrayInputStream(file) {
            override fun close() {
                closed = true
            }
        }
        assertContentEquals(inside, open(input))
        assertFalse(closed)
    }

    /** A drive pulled out mid-way is not a damaged backup. */
    @Test fun aFileThatCannotBeReadIsNotCalledDamaged() {
        val failing = object : InputStream() {
            private var at = 0
            override fun read(): Int = if (at < 200_000) file[at++].toInt() and 0xFF else throw IOException("unplugged")
        }
        assertEquals("unplugged", assertFailsWith<IOException> { open(failing) }.message)
    }

    /** Files from a phone's storage come in whatever pieces it likes. */
    @Test fun itOpensFromAStreamThatGivesALittleAtATime() {
        val random = Random(3)
        val slow = object : InputStream() {
            private val from = ByteArrayInputStream(file)
            override fun read(): Int = from.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int = from.read(b, off, minOf(len, 1 + random.nextInt(900)))
        }
        assertContentEquals(inside, open(slow))
    }

    @Test fun anEncryptedBackupIsToldFromAnOrdinaryOne() {
        val input = ByteArrayInputStream(file)
        assertTrue(LockedBackup.isLocked(input))
        assertEquals(file.size, input.available(), "it must be left where it was")
        assertFalse(LockedBackup.isLocked(ByteArrayInputStream(zipOf(listOf("backup.json" to ByteArray(100))))))
        assertFalse(LockedBackup.isLocked(ByteArrayInputStream(ByteArray(0))))
        assertFalse(LockedBackup.isLocked(ByteArrayInputStream(file.copyOf(40))))
    }

    private companion object {
        const val TWICE = "~~~"
    }
}

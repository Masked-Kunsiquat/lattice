package com.lattice.core.data.daylio

import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.daylio.DaylioFixtures.JPEG
import com.lattice.core.data.daylio.DaylioFixtures.PNG
import com.lattice.core.data.daylio.DaylioFixtures.checksum
import com.lattice.core.data.daylio.DaylioFixtures.document
import com.lattice.core.data.daylio.DaylioFixtures.entry
import com.lattice.core.data.daylio.DaylioFixtures.ftyp
import com.lattice.core.data.daylio.DaylioFixtures.zip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** A file that can be opened any number of times. */
internal fun openBytes(bytes: ByteArray): OpenFile = { block ->
    var pos = 0
    block(
        BackupSource { buffer ->
            if (pos >= bytes.size) {
                -1
            } else {
                val n = minOf(buffer.size, bytes.size - pos)
                bytes.copyInto(buffer, 0, pos, pos + n)
                pos += n
                n
            }
        },
    )
}

class DaylioReaderTest {
    private val walker = JavaZipWalker()

    private fun docWith(vararg assets: DaylioAssetRow) = document(
        entries = listOf(entry(1, 1_650_000_000_000L, tags = listOf(10), assets = assets.map { it.id })),
        assets = assets.toList(),
    )

    @Test
    fun readsAssetsByChecksumWithLeadingSlash() = runTest {
        val doc = docWith(DaylioAssetRow(1, checksum('a'), 1))
        val backup = readDaylio(openBytes(zip(doc, mapOf("/assets/photos/2022/4/${checksum('a')}" to JPEG))), walker)
        assertEquals(doc, backup.document)
        assertEquals(DaylioAsset(1, "/assets/photos/2022/4/${checksum('a')}", AssetKind.IMAGE, "jpg"), backup.assets[1])
    }

    @Test
    fun sniffsKinds() = runTest {
        val cases = listOf(
            Triple('a', JPEG, AssetKind.IMAGE to "jpg"),
            Triple('b', PNG, AssetKind.IMAGE to "png"),
            Triple('c', ftyp("heic"), AssetKind.IMAGE to "heic"),
            Triple('d', ftyp("M4A "), AssetKind.OTHER to "m4a"),
            Triple('e', ftyp("isom"), AssetKind.OTHER to "mp4"),
            Triple('f', ftyp("qt  "), AssetKind.OTHER to "mov"),
            Triple('g', ftyp("3gp5"), AssetKind.OTHER to "3gp"),
            Triple('h', ByteArray(16) { 7 }, AssetKind.OTHER to "bin"),
        )
        val assets = cases.mapIndexed { i, (c, _, _) -> DaylioAssetRow(i + 1L, checksum(c), 1) }
        val members = cases.associate { (c, bytes, _) -> "assets/x/2022/1/${checksum(c)}" to bytes }
        val backup = readDaylio(openBytes(zip(docWith(*assets.toTypedArray()), members)), walker)
        cases.forEachIndexed { i, (_, _, expected) ->
            val a = backup.assets.getValue(i + 1L)
            assertEquals(expected, a.kind to a.extension)
        }
    }

    @Test
    fun missingAssetMemberIsDamaged() = runTest {
        val doc = docWith(DaylioAssetRow(1, checksum('a'), 1))
        val e = assertFailsWith<DaylioFormatException> { readDaylio(openBytes(zip(doc)), walker) }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }

    @Test
    fun notAZipIsRefused() = runTest {
        val e = assertFailsWith<DaylioFormatException> { readDaylio(openBytes("hello, not a zip".encodeToByteArray()), walker) }
        assertEquals(DaylioProblem.NOT_A_BACKUP, e.problem)
    }

    @Test
    fun zipWithoutJsonIsRefused() = runTest {
        val bytes = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry("photo"))
                z.write(JPEG)
                z.closeEntry()
            }
        }.toByteArray()
        val e = assertFailsWith<DaylioFormatException> { readDaylio(openBytes(bytes), walker) }
        assertEquals(DaylioProblem.NOT_A_BACKUP, e.problem)
    }

    @Test
    fun jsonOverCapIsDamaged() = runTest {
        val e = assertFailsWith<DaylioFormatException> { readDaylio(openBytes(zip(document())), walker, jsonCap = 10) }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }

    @Test
    fun zipOverCapIsDamaged() = runTest {
        val e = assertFailsWith<DaylioFormatException> { readDaylio(openBytes(zip(document())), JavaZipWalker(cap = 20)) }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }

    @Test
    fun aMemberInflatingPastTheBudgetIsDamaged() = runTest {
        val doc = document()
        // 4 MB of zeros compresses to a few KB; nobody reads it, so the walker drains it itself.
        val bytes = zip(doc, mapOf("unused/${checksum('z')}" to ByteArray(4 * 1024 * 1024)))
        val e = assertFailsWith<DaylioFormatException> {
            readDaylio(openBytes(bytes), JavaZipWalker(cap = DAYLIO_ZIP_CAP, inflatedCap = 1024 * 1024))
        }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }

    @Test
    fun tooManyMembersIsDamaged() = runTest {
        val members = (1..5).associate { "x/empty$it" to ByteArray(0) }
        val e = assertFailsWith<DaylioFormatException> {
            readDaylio(openBytes(zip(document(), members)), walker, memberCap = 3)
        }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }

    @Test
    fun twoJsonMembersAreRefused() = runTest {
        // Which one is the backup? Refused rather than letting the last one win.
        val second = DaylioFixtures.bytes(document(entries = listOf(entry(9, 1_660_000_000_000L))), base64 = true)
        val e = assertFailsWith<DaylioFormatException> {
            readDaylio(openBytes(zip(document(), mapOf("other.daylio" to second))), walker)
        }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }

    @Test
    fun readUpToKeepsExactlyTheLimit() {
        for (size in listOf(0, 1, 64 * 1024, 64 * 1024 + 1, 200_000)) {
            val data = ByteArray(size) { it.toByte() }
            val got = sourceOf(data).readUpTo(size)
            assertEquals(size, got?.size, "size $size")
            assertTrue(data.contentEquals(got))
            assertEquals(null, sourceOf(data + 1).readUpTo(size), "size $size + 1")
        }
    }

    @Test
    fun aFullReadReturnsItsBufferWithoutACopy() {
        // At the limit the buffer is already the exact size: no second array of the same size.
        val limit = 200_000
        val allocations = mutableListOf<Int>()
        val got = sourceOf(ByteArray(limit)).readUpTo(limit, onAllocate = { allocations += it })
        assertEquals(limit, got?.size)
        // Grows no further than the limit, and allocates a limit-sized array once (no final copy).
        assertTrue(allocations.all { it <= limit }, "grew past the limit: $allocations")
        assertEquals(1, allocations.count { it == limit }, "copied at the end: $allocations")
    }

    private fun sourceOf(bytes: ByteArray): com.lattice.core.data.backup.BackupSource {
        var pos = 0
        return com.lattice.core.data.backup.BackupSource { buffer ->
            if (pos >= bytes.size) {
                -1
            } else {
                val n = minOf(buffer.size, bytes.size - pos)
                bytes.copyInto(buffer, 0, pos, pos + n)
                pos += n
                n
            }
        }
    }

    @Test
    fun anErrorFromTheVisitorPassesThroughUnchanged() = runTest {
        // A failing write in saveOtherAttachments (a provider's IllegalArgumentException) is not a damaged file.
        val e = assertFailsWith<IllegalArgumentException> {
            walker.walk(openBytesSource(zip(document()))) { _, _ -> throw IllegalArgumentException("the folder refused the file") }
        }
        assertEquals("the folder refused the file", e.message)
    }

    private fun openBytesSource(bytes: ByteArray) = sourceOf(bytes)

    @Test
    fun aRepeatedMemberPathIsDamaged() = runTest {
        // The reader and the importer could otherwise look at different copies of one path.
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('a'), 1)))
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("backup.daylio"))
            z.write(DaylioFixtures.bytes(doc, base64 = true))
            z.closeEntry()
            // ZipOutputStream refuses a repeated name: write another path and patch it below.
            z.putNextEntry(java.util.zip.ZipEntry("p/${checksum('a')}"))
            z.write(ftyp("M4A "))
            z.closeEntry()
            z.putNextEntry(java.util.zip.ZipEntry("q/${checksum('a')}"))
            z.write(DaylioFixtures.JPEG)
            z.closeEntry()
        }
        val bytes = out.toByteArray()
        // Rename "q/" to "p/" in both the local header and the central directory: two members, one path.
        val name = "q/${checksum('a')}".encodeToByteArray()
        var i = 0
        while (i <= bytes.size - name.size) {
            if (bytes.copyOfRange(i, i + name.size).contentEquals(name)) bytes[i] = 'p'.code.toByte()
            i++
        }
        val e = assertFailsWith<DaylioFormatException> { readDaylio(openBytes(bytes), walker) }
        assertEquals(DaylioProblem.DAMAGED, e.problem)
    }
}

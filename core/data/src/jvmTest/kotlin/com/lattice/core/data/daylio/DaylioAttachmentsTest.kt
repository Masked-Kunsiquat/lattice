package com.lattice.core.data.daylio

import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.daylio.DaylioFixtures.JPEG
import com.lattice.core.data.daylio.DaylioFixtures.checksum
import com.lattice.core.data.daylio.DaylioFixtures.document
import com.lattice.core.data.daylio.DaylioFixtures.entry
import com.lattice.core.data.daylio.DaylioFixtures.ftyp
import com.lattice.core.data.daylio.DaylioFixtures.zip
import com.lattice.core.data.repository.ok
import com.lattice.core.data.util.AppError
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class DaylioAttachmentsTest {
    private val walker = JavaZipWalker()

    private class Saved(val mime: String, val bytes: ByteArrayOutputStream = ByteArrayOutputStream(), var largestWrite: Int = 0)

    private fun recorder(into: MutableMap<String, Saved>): CreateFile = { name, mime, write ->
        val saved = Saved(mime)
        into[name] = saved
        write(
            BackupSink { b, off, len ->
                saved.largestWrite = maxOf(saved.largestWrite, len)
                saved.bytes.write(b, off, len)
            },
        )
    }

    @Test
    fun namesFromEntryDateAndContent() {
        assertEquals("daylio-2022-05-03-1.m4a", attachmentFileName(LocalDate(2022, 5, 3), 1, "m4a"))
    }

    @Test
    fun onlyOtherAssetsAreSaved() = runTest {
        val m4a = ftyp("M4A ") + byteArrayOf(9, 9)
        val mp4 = ftyp("isom") + byteArrayOf(8)
        val assets = listOf(DaylioAssetRow(1, checksum('a'), 1), DaylioAssetRow(2, checksum('b'), 2), DaylioAssetRow(3, checksum('c'), 2))
        // Two entries on 2022-04-15 (UTC): the second holds two attachments, numbered on.
        val doc = document(
            entries = listOf(
                entry(1, 1_650_000_000_000L, assets = listOf(1, 2)),
                entry(2, 1_650_010_000_000L, assets = listOf(3)),
            ),
            assets = assets,
        )
        val open = openBytes(zip(doc, mapOf("p/${checksum('a')}" to JPEG, "a/${checksum('b')}" to m4a, "v/${checksum('c')}" to mp4)))
        val backup = readDaylio(open, walker)
        val saved = LinkedHashMap<String, Saved>()
        assertEquals(2, ok(saveOtherAttachments(backup, open, walker, recorder(saved))))
        assertEquals(setOf("daylio-2022-04-15-1.m4a", "daylio-2022-04-15-2.mp4"), saved.keys)
        assertEquals("audio/mp4", saved.getValue("daylio-2022-04-15-1.m4a").mime)
        assertEquals("video/mp4", saved.getValue("daylio-2022-04-15-2.mp4").mime)
        assertContentEquals(m4a, saved.getValue("daylio-2022-04-15-1.m4a").bytes.toByteArray())
    }

    /** #186: a retry after a failure partway writes only what the folder is missing, under the names it would have had. */
    @Test
    fun aRetrySkipsWhatTheFolderHas() = runTest {
        val doc = document(
            entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1, 2))),
            assets = listOf(DaylioAssetRow(1, checksum('b'), 2), DaylioAssetRow(2, checksum('c'), 2)),
        )
        val open = openBytes(zip(doc, mapOf("a/${checksum('b')}" to ftyp("M4A "), "v/${checksum('c')}" to ftyp("isom"))))
        val backup = readDaylio(open, walker)
        val done = mutableSetOf<String>()
        val first = LinkedHashMap<String, Saved>()
        val record = recorder(first)
        val full: CreateFile = { name, mime, write -> if (first.size == 1) throw java.io.IOException("the folder is full") else record(name, mime, write) }
        assertTrue(saveOtherAttachments(backup, open, walker, full, done) is com.lattice.core.data.util.DataResult.Error)
        assertEquals(setOf("daylio-2022-04-15-1.m4a"), first.keys)

        val second = LinkedHashMap<String, Saved>()
        assertEquals(2, ok(saveOtherAttachments(backup, open, walker, recorder(second), done)))
        assertEquals(setOf("daylio-2022-04-15-2.mp4"), second.keys)
        // Nothing left: no file is written, and the folder still holds two.
        val third = LinkedHashMap<String, Saved>()
        assertEquals(2, ok(saveOtherAttachments(backup, open, walker, recorder(third), done)))
        assertEquals(emptySet(), third.keys)
    }

    @Test
    fun streamsWithoutWholeByteArray() = runTest {
        val big = ftyp("isom") + ByteArray(10 * 1024 * 1024) { it.toByte() }
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('v'), 2)))
        val open = openBytes(zip(doc, mapOf("v/${checksum('v')}" to big)))
        val saved = LinkedHashMap<String, Saved>()
        assertEquals(1, ok(saveOtherAttachments(readDaylio(open, walker), open, walker, recorder(saved))))
        val file = saved.values.single()
        assertEquals(big.size, file.bytes.size())
        assertTrue(file.largestWrite <= 64 * 1024, "largest write ${file.largestWrite}")
    }

    @Test
    fun anAttachmentOverTheCapStopsWithAnError() = runTest {
        val big = ftyp("isom") + ByteArray(4096)
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('v'), 2)))
        val open = openBytes(zip(doc, mapOf("v/${checksum('v')}" to big)))
        val saved = LinkedHashMap<String, Saved>()
        val result = saveOtherAttachments(readDaylio(open, walker), open, walker, recorder(saved), cap = 1000)
        assertEquals(AppError.ValidationError.DaylioRefused(DaylioProblem.DAMAGED), (result as com.lattice.core.data.util.DataResult.Error).throwable)
        assertTrue(saved.values.all { it.bytes.size() <= 1000 })
    }

    @Test
    fun aRepeatedMemberIsSavedOnce() = runTest {
        val m4a = ftyp("M4A ")
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('a'), 2)))
        val open = openBytes(zip(doc, mapOf("a/${checksum('a')}" to m4a)))
        val backup = readDaylio(open, walker)
        // A zip that lists the same member path twice.
        val twice = ZipWalker { source, visit ->
            walker.walk(source) { path, member ->
                if (path.endsWith(checksum('a'))) {
                    val bytes = member.readUpTo(1_000)!!
                    repeat(2) { visit(path, openSource(bytes)) }
                } else {
                    visit(path, member)
                }
            }
        }
        val saved = LinkedHashMap<String, Saved>()
        assertEquals(1, ok(saveOtherAttachments(backup, open, twice, recorder(saved))))
        assertEquals(1, saved.size)
    }

    private fun openSource(bytes: ByteArray): com.lattice.core.data.backup.BackupSource {
        var pos = 0
        return com.lattice.core.data.backup.BackupSource { buffer ->
            if (pos >= bytes.size) {
                -1
            } else {
                minOf(buffer.size, bytes.size - pos).also { n ->
                    bytes.copyInto(buffer, 0, pos, pos + n)
                    pos += n
                }
            }
        }
    }

    @Test
    fun aSharedMemberIsNamedByItsFirstEntry() = runTest {
        val doc = document(
            entries = listOf(
                entry(1, 1_650_000_000_000L, assets = listOf(1)), // 2022-04-15
                entry(2, 1_650_100_000_000L, assets = listOf(2)), // 2022-04-16
            ),
            assets = listOf(DaylioAssetRow(1, checksum('m'), 2), DaylioAssetRow(2, checksum('m'), 2)),
        )
        val open = openBytes(zip(doc, mapOf("a/${checksum('m')}" to ftyp("M4A "))))
        val saved = LinkedHashMap<String, Saved>()
        assertEquals(1, ok(saveOtherAttachments(readDaylio(open, walker), open, walker, recorder(saved))))
        assertEquals(listOf("daylio-2022-04-15-1.m4a"), saved.keys.toList())
    }

    @Test
    fun aMemberMissingOnTheSecondReadIsAnError() = runTest {
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('m'), 2)))
        val backup = readDaylio(openBytes(zip(doc, mapOf("a/${checksum('m')}" to ftyp("M4A ")))), walker)
        // The picked file changed since it was read: the attachment is gone.
        val result = saveOtherAttachments(backup, openBytes(zip(doc)), walker, recorder(LinkedHashMap()))
        assertEquals(AppError.ValidationError.DaylioRefused(DaylioProblem.DAMAGED), (result as com.lattice.core.data.util.DataResult.Error).throwable)
    }

    /** #102: what saveOtherAttachments would write, counted without the journal. */
    @Test
    fun otherAttachmentsAreCountedPerMember() = runTest {
        val doc = document(
            entries = listOf(
                entry(1, 1_650_000_000_000L, assets = listOf(1, 2)),
                entry(2, 1_650_100_000_000L, assets = listOf(3, 4)),
            ),
            assets = listOf(
                DaylioAssetRow(1, checksum('a'), 1), // a photo
                DaylioAssetRow(2, checksum('m'), 2), // two rows, one member
                DaylioAssetRow(3, checksum('m'), 2),
                DaylioAssetRow(4, checksum('v'), 2),
                DaylioAssetRow(5, checksum('u'), 2), // no entry uses it
            ),
        )
        val members = mapOf(
            "p/${checksum('a')}" to JPEG,
            "a/${checksum('m')}" to ftyp("M4A "),
            "v/${checksum('v')}" to ftyp("isom"),
            "u/${checksum('u')}" to ftyp("M4A "),
        )
        assertEquals(2, otherAttachmentCount(readDaylio(openBytes(zip(doc, members)), walker)))
        val photosOnly = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('a'), 1)))
        assertEquals(0, otherAttachmentCount(readDaylio(openBytes(zip(photosOnly, mapOf("p/${checksum('a')}" to JPEG))), walker)))
    }
}

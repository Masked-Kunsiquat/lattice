package com.lattice.core.data.backup

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.repository.RepoFixture
import com.lattice.core.data.repository.ok
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant

class BackupRepositoryV3Test {
    private lateinit var f: RepoFixture
    private lateinit var backup: BackupRepository

    @BeforeTest
    fun setUp() {
        f = RepoFixture()
        backup = BackupRepository(f.db, f.clock)
    }

    @AfterTest
    fun tearDown() = f.close()

    private fun BackupDocument.undated() = copy(exportedAt = Instant.DISTANT_PAST)
    private fun String.bytes() = encodeToByteArray()

    private val nameA = "11111111-2222-3333-4444-555555555555"
    private val nameB = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"

    private fun photo(id: Long, entryId: Long = 1, fileName: String = nameA, position: Int = 0) =
        PhotoRow(id, entryId, fileName, position, 640, 480, 100 + id)

    private suspend fun docWith(vararg photos: PhotoRow): BackupDocument = backup.snapshot().copy(
        entries = listOf(EntryRow(1, EntryKind.ENTRY, 10, "2026-12-04", null, null, "hi", 10, 10)),
        trackers = emptyList(), trackerEvents = emptyList(), people = emptyList(), personHandles = emptyList(),
        contacts = emptyList(), mentions = emptyList(), contexts = emptyList(), details = emptyList(), dates = emptyList(),
        gifts = emptyList(), personLabels = emptyList(), personLinks = emptyList(), stayInTouch = emptyList(),
        photos = photos.toList(),
    )

    private val v2Json = """{"app":"lattice","formatVersion":2,"exportedAt":1000,"entries":[],"trackers":[],
        |"trackerEvents":[],"people":[],"personHandles":[],"contacts":[],"mentions":[],"contexts":[],
        |"detailCategories":[],"details":[],"dates":[],"gifts":[],"relationshipLabels":[],"personLabels":[],
        |"personLinks":[],"stayInTouch":[]}""".trimMargin()

    @Test fun v3RoundTripsPhotos() = runTest {
        val doc = docWith(photo(1), photo(2, fileName = nameB, position = 1))
        val decoded = BackupCodec.decode(BackupCodec.encode(doc))
        assertEquals(doc, decoded)
        ok(backup.replaceAll(decoded))
        assertEquals(doc.undated(), backup.snapshot().undated())
        assertEquals(2, backup.snapshot().photos.size)
    }

    @Test fun v2FileImportsWithNoPhotos() = runTest {
        val doc = BackupCodec.decode(v2Json.bytes())
        assertTrue(doc.photos.isEmpty())
        assertEquals(3, doc.formatVersion)
        ok(backup.replaceAll(doc))
        assertTrue(backup.snapshot().photos.isEmpty())
    }

    @Test fun v2FileWithPhotosIsRefused() {
        val bad = v2Json.replace("\"stayInTouch\":[]", "\"stayInTouch\":[],\"photos\":[]")
        assertFailsWith<BackupFormatException> { BackupCodec.decode(bad.bytes()) }
    }

    @Test fun photoForMissingEntryIsRefused() = runTest {
        assertFailsWith<BackupFormatException> { BackupCodec.decode(BackupCodec.encode(docWith(photo(1, entryId = 99)))) }
    }

    @Test fun badFileNameIsRefused() = runTest {
        for (name in listOf("../x", "", nameB.uppercase(), nameA + "0", "11111111-2222-3333-4444-55555555555/")) {
            assertFailsWith<BackupFormatException>(name) {
                BackupCodec.decode(BackupCodec.encode(docWith(photo(1, fileName = name))))
            }
        }
    }

    @Test fun duplicateFileNameIsRefused() = runTest {
        assertFailsWith<BackupFormatException> {
            BackupCodec.decode(BackupCodec.encode(docWith(photo(1), photo(2, position = 1))))
        }
    }

    @Test fun badNumbersAreRefused() = runTest {
        val cases = listOf(
            listOf(photo(0)),
            listOf(photo(1), photo(1, fileName = nameB)),
            listOf(photo(1, position = -1)),
            listOf(photo(1).copy(width = 0)),
            listOf(photo(1).copy(height = -5)),
        )
        for (c in cases) {
            assertFailsWith<BackupFormatException>(c.toString()) { BackupCodec.decode(BackupCodec.encode(docWith(*c.toTypedArray()))) }
        }
    }

    @Test fun replaceAllReplacesPhotos() = runTest {
        ok(backup.replaceAll(docWith(photo(1))))
        assertEquals(listOf(nameA), f.db.photoDao().all().map { it.fileName })
        ok(backup.replaceAll(docWith(photo(7, fileName = nameB))))
        assertEquals(listOf(nameB), f.db.photoDao().all().map { it.fileName })
        assertEquals(listOf(7L), backup.snapshot().photos.map { it.id })
    }

    @Test fun aBadPhotoRowChangesNothing() = runTest {
        ok(backup.replaceAll(docWith(photo(1))))
        val before = backup.snapshot()
        // Bypasses the codec: the database must still refuse a duplicate file name and roll back.
        val bad = docWith(photo(2, fileName = nameB), photo(3, fileName = nameB, position = 1))
        assertIs<DataResult.Error>(backup.replaceAll(bad))
        assertEquals(before.undated(), backup.snapshot().undated())
        assertEquals(listOf(nameA), f.db.photoDao().all().map { it.fileName })
    }
}

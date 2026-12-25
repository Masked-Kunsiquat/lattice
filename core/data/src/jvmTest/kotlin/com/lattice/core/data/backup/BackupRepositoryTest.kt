package com.lattice.core.data.backup

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.db.entities.SnoozeEntity
import com.lattice.core.data.repository.NOON
import com.lattice.core.data.repository.RepoFixture
import com.lattice.core.data.repository.ok
import com.lattice.core.data.util.DataResult
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class BackupRepositoryTest {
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

    /** A valid document with one row in every people-memory table, built on the seeded built-ins. */
    private suspend fun fullDoc(): BackupDocument {
        val base = backup.snapshot()
        return base.copy(
            people = listOf(PersonRow(1, "Sam", 5, false), PersonRow(2, "Alex", 6, false)),
            personHandles = listOf(PersonHandleRow("alex", 2, true), PersonHandleRow("sam", 1, true)),
            entries = listOf(EntryRow(1, com.lattice.core.data.db.EntryKind.ENTRY, 10, "2026-12-04", null, null, "hi", 10, 10)),
            trackers = emptyList(), trackerEvents = emptyList(), contacts = emptyList(), mentions = emptyList(), contexts = emptyList(),
            detailCategories = base.detailCategories + DetailCategoryRow(50, "Gifts they like", null, 7, true),
            details = listOf(PersonDetailRow(1, 1, 50, "tea", 1, 11, 12)),
            dates = listOf(PersonDateRow(1, 1, "Birthday", 3, 9, 1990, true, 7, 13)),
            gifts = listOf(GiftRow(1, 1, "scarf", "birthday", GiftStatus.GIVEN, "2026-11-01", "2026-12-01", 14, 15)),
            relationshipLabels = base.relationshipLabels + RelationshipLabelRow(60, "Neighbour", null, 9),
            personLabels = listOf(PersonLabelRow(1, 60)),
            personLinks = listOf(PersonLinkRow(1, 1, 2, "sister", "brother")),
            stayInTouch = listOf(StayInTouchRow(1, 2, 16)),
        )
    }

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

    private suspend fun BackupDocument.imported() {
        ok(backup.replaceAll(BackupCodec.decode(BackupCodec.encode(this))))
    }

    @Test fun roundTripsEveryTable() = runTest {
        val doc = fullDoc()
        doc.imported()
        val after = backup.snapshot()
        assertEquals(doc.undated(), after.undated())
        assertTrue(listOf(after.details, after.dates, after.gifts, after.personLabels, after.personLinks, after.stayInTouch).all { it.size == 1 })
        // And into a second, fresh database.
        val other = RepoFixture()
        try {
            ok(BackupRepository(other.db, other.clock).replaceAll(BackupCodec.decode(BackupCodec.encode(doc))))
            assertEquals(doc.undated(), BackupRepository(other.db, other.clock).snapshot().undated())
        } finally {
            other.close()
        }
    }

    @Test fun aCustomCategoryNamedLikeABuiltInStaysCustom() = runTest {
        val base = fullDoc()
        val doc = base.copy(detailCategories = base.detailCategories + DetailCategoryRow(51, "Notes", null, 8, false))
        doc.imported()
        val after = backup.snapshot()
        assertEquals(doc.undated(), after.undated())
        assertEquals(listOf("notes"), after.detailCategories.filter { it.name == "Notes" }.mapNotNull { it.builtinKey })
    }

    @Test fun aFileMissingABuiltInGetsItBack() = runTest {
        val base = fullDoc()
        val doc = base.copy(detailCategories = base.detailCategories.filter { it.builtinKey != "dislikes" })
        doc.imported()
        val after = backup.snapshot()
        val dislikes = after.detailCategories.filter { it.builtinKey == "dislikes" }
        assertEquals(1, dislikes.size)
        assertEquals("Dislikes", dislikes.single().name)
        assertEquals(after.detailCategories.maxOf { it.sortOrder }, dislikes.single().sortOrder)
    }

    @Test fun importClearsSnoozes() = runTest {
        f.db.reminderDao().upsertSnooze(SnoozeEntity("x", "2026-12-10"))
        assertEquals(1, f.db.reminderDao().snoozesNow().size)
        fullDoc().imported()
        assertEquals(0, f.db.reminderDao().snoozesNow().size)
    }

    @Test fun rejectsBrokenReferences() = runTest {
        val good = fullDoc()
        val d = good.details.single()
        val cases = mapOf(
            "missing category" to good.copy(details = listOf(d.copy(categoryId = 99))),
            "missing person" to good.copy(details = listOf(d.copy(personId = 99))),
            "missing source entry" to good.copy(details = listOf(d.copy(sourceEntryId = 99))),
            "self link" to good.copy(personLinks = listOf(PersonLinkRow(1, 1, 1, "a", "b"))),
            "reversed link" to good.copy(personLinks = listOf(PersonLinkRow(1, 2, 1, "a", "b"))),
            "duplicate builtin key" to good.copy(detailCategories = good.detailCategories + good.detailCategories.first().copy(id = 77)),
            "month 13" to good.copy(dates = listOf(good.dates.single().copy(month = 13))),
            "day 32" to good.copy(dates = listOf(good.dates.single().copy(day = 32))),
            "bad boughtOn" to good.copy(gifts = listOf(good.gifts.single().copy(boughtOn = "yesterday"))),
            "bad givenOn" to good.copy(gifts = listOf(good.gifts.single().copy(givenOn = "2026-13-01"))),
        )
        for ((name, doc) in cases) {
            assertFailsWith<BackupFormatException>(name) { BackupCodec.decode(BackupCodec.encode(doc)) }
        }
        val badStatus = BackupCodec.encode(good).decodeToString().replace("\"status\":\"given\"", "\"status\":\"lost\"")
        assertFailsWith<BackupFormatException>("status") { BackupCodec.decode(badStatus.bytes()) }
    }

    @Test fun aFileMustHaveEveryKey() = runTest {
        val json = BackupCodec.encode(fullDoc()).decodeToString()
        for (key in NEW_KEYS) {
            val cut = json.replace(Regex(",\"$key\":\\[[^]]*]"), "")
            assertTrue(cut != json, key)
            assertFailsWith<BackupFormatException>(key) { BackupCodec.decode(cut.bytes()) }
        }
    }

    @Test fun roundTripsPhotos() = runTest {
        val doc = docWith(photo(1), photo(2, fileName = nameB, position = 1))
        val decoded = BackupCodec.decode(BackupCodec.encode(doc))
        assertEquals(doc, decoded)
        ok(backup.replaceAll(decoded))
        assertEquals(doc.undated(), backup.snapshot().undated())
        assertEquals(2, backup.snapshot().photos.size)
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

    @Test fun peoplesPhotosRoundTrip() = runTest {
        val doc = docWith(photo(1)).copy(
            people = listOf(PersonRow(1, "Sam", 5, false), PersonRow(2, "Alex", 6, false)),
            personHandles = listOf(PersonHandleRow("alex", 2, true), PersonHandleRow("sam", 1, true)),
            personPhotos = listOf(PersonPhotoRow(1, nameB, 1024, 1024)),
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(doc))
        assertEquals(doc, decoded)
        ok(backup.replaceAll(decoded))
        assertEquals(doc.undated(), backup.snapshot().undated())
        assertEquals(listOf(nameB), f.db.photoDao().personPhotos().first().map { it.fileName })
        // Both lists are "in use"; the one count and the one name list see both.
        assertEquals(setOf(nameA, nameB), backup.photoFileNames())
        assertEquals(2, f.db.photoDao().count())
        // Importing a file without people's photos removes them.
        ok(backup.replaceAll(docWith(photo(1)).copy(people = emptyList(), personHandles = emptyList(), personPhotos = emptyList())))
        assertEquals(0, f.db.photoDao().personPhotoCount())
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

    private companion object {
        /** The people-memory lists and photos: each is required. */
        val NEW_KEYS = listOf(
            "detailCategories", "details", "dates", "gifts", "relationshipLabels", "personLabels", "personLinks", "stayInTouch",
            "photos", "personPhotos",
        )
    }
}

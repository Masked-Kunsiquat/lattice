package com.lattice.core.data.daylio

import com.lattice.core.data.daylio.DaylioFixtures.JPEG
import com.lattice.core.data.daylio.DaylioFixtures.checksum
import com.lattice.core.data.daylio.DaylioFixtures.document
import com.lattice.core.data.daylio.DaylioFixtures.entry
import com.lattice.core.data.daylio.DaylioFixtures.ftyp
import com.lattice.core.data.daylio.DaylioFixtures.zip
import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.mood.Face
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.photos.StoredPhoto
import com.lattice.core.data.repository.RepoFixture
import com.lattice.core.data.repository.ok
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone

class DaylioImporterTest {
    /** Records what it is handed; can refuse or cancel. */
    private class RecordingStore(private val inner: InMemoryPhotoStore = InMemoryPhotoStore()) : PhotoStore by inner {
        var adds = 0
        var largest = 0
        var refuse = false
        var cancel = false
        override suspend fun add(bytes: ByteArray): DataResult<StoredPhoto> {
            adds++
            largest = maxOf(largest, bytes.size)
            if (cancel) throw CancellationException("left the screen")
            inner.fail = refuse
            return inner.add(bytes)
        }
    }

    private val f = RepoFixture()
    private val store = RecordingStore()
    private val importer = DaylioImporter(f.db, f.journal, store, f.clock)
    private val walker = JavaZipWalker()
    private val dao get() = f.db.backupDao()

    @AfterTest fun close() = f.close()

    private suspend fun backupOf(doc: DaylioDocument, members: Map<String, ByteArray> = emptyMap()): Pair<DaylioBackup, OpenFile> {
        val open = openBytes(zip(doc, members))
        return readDaylio(open, walker) to open
    }

    private suspend fun rowsFor(doc: DaylioDocument) = defaultRows(doc, f.trackers.all().first())

    private suspend fun run(
        doc: DaylioDocument,
        members: Map<String, ByteArray> = emptyMap(),
        edit: (List<ActivityRow>) -> List<ActivityRow> = {
            it
        },
    ): DataResult<DaylioImportReport> {
        val (backup, open) = backupOf(doc, members)
        return importer.import(backup, edit(rowsFor(doc)), open, walker)
    }

    @Test
    fun importsCheckInsAtOriginalTimeAndDate() = runTest {
        // 03:30 UTC on the 15th, written 5 h behind UTC: the 14th. The clock's zone is UTC.
        val late = entry(1, 1_647_315_000_000L, offset = -5 * 3_600_000L)
        // 2022-03-13 07:30 UTC, the US spring-forward morning, written at -4 h (after the change): 03:30 on the 13th.
        val dst = entry(2, 1_647_156_600_000L, offset = -4 * 3_600_000L)
        val report = ok(run(document(entries = listOf(late, dst))))
        assertEquals(2, report.entries)
        val rows = dao.entries().sortedBy { it.occurredAt }
        assertEquals(listOf("2022-03-13", "2022-03-14"), rows.map { it.localDate })
        assertEquals(listOf(1_647_156_600_000L, 1_647_315_000_000L), rows.map { it.occurredAt })
        assertTrue(rows.all { it.kind == EntryKind.CHECKIN && it.energy == null && it.valence == Face.GREAT.valence })
        assertEquals(TimeZone.UTC, f.clock.timeZone())
    }

    @Test
    fun mapsMoodTapsSleepAndCountOne() = runTest {
        val tags = listOf(
            DaylioTag(10, "walk", 1, 1, 0),
            DaylioTag(11, "6-8 hours", 2, 1, 0),
            DaylioTag(12, "old thing", 2, 2, 1),
            DaylioTag(13, "espresso", 2, 3, 0),
        )
        val doc = document(tags = tags, entries = listOf(entry(1, 1_650_000_000_000L, mood = 4, tags = listOf(10, 11, 12, 13))))
        val coffee = f.trackerId("coffee")
        ok(run(doc) { rows -> rows.map { if (it.tagId == 13L) it.copy(choice = ActivityChoice.ExistingTracker(coffee)) else it } })
        val entry = dao.entries().single()
        assertEquals(Face.BAD.valence, entry.valence)
        val events = dao.trackerEvents().associateBy { it.trackerId }
        assertTrue(events.values.all { it.source == EventSource.TAP })
        assertEquals(null, events.getValue(f.trackerId("walk")).value)
        assertEquals(7.0, events.getValue(f.trackerId("sleep")).value)
        assertEquals(1.0, events.getValue(coffee).value)
        val created = f.trackers.all().first().single { it.tag == "old_thing" }
        assertEquals("old thing", created.label)
        assertEquals(false, created.onBoard)
        assertEquals(true, created.archived)
        assertEquals(null, events.getValue(created.id).value)
    }

    @Test
    fun clashingNameGetsDaylioLabel() = runTest {
        val doc = document(tags = listOf(DaylioTag(10, "Coffee", 1, 1, 0)), entries = listOf(entry(1, 1_650_000_000_000L, tags = listOf(10))))
        ok(run(doc))
        val created = f.trackers.all().first().single { it.tag == "coffee_2" }
        assertEquals("Coffee (Daylio)", created.label)
    }

    @Test
    fun placesAndContextsComeFromTheTokenLine() = runTest {
        val tags = listOf(DaylioTag(10, "Green Park", 1, 1, 0), DaylioTag(11, "road trip", 1, 2, 0), DaylioTag(12, "ignored", 1, 3, 0))
        val doc = document(tags = tags, entries = listOf(entry(1, 1_650_000_000_000L, tags = listOf(10, 11, 12), note = "<b>hi</b>", title = "Day")))
        ok(
            run(doc) { rows ->
                rows.map {
                    when (it.tagId) {
                        10L -> it.copy(choice = ActivityChoice.Place)
                        11L -> it.copy(choice = ActivityChoice.Context)
                        else -> it.copy(choice = ActivityChoice.Skip)
                    }
                }
            },
        )
        assertEquals("Day\nhi\n~green_park +road_trip", dao.entries().single().text)
        val contexts = dao.contexts().map { it.kind to it.value }.toSet()
        assertEquals(setOf(ContextKind.PLACE to "green_park", ContextKind.CONTEXT to "road_trip"), contexts)
        assertEquals(0, dao.trackerEvents().size)
        assertTrue(f.trackers.all().first().none { it.tag == "ignored" })
    }

    @Test
    fun noContactsWritten() = runTest {
        ok(run(document(entries = listOf(entry(1, 1_650_000_000_000L, tags = listOf(10), note = "with @nobody")))))
        assertEquals(0, dao.contacts().size)
    }

    @Test
    fun photosComeInOrderAndOthersAreNotPhotos() = runTest {
        val assets = listOf(DaylioAssetRow(1, checksum('b'), 1), DaylioAssetRow(2, checksum('a'), 1), DaylioAssetRow(3, checksum('c'), 2))
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1, 2, 3))), assets = assets)
        val members = mapOf(
            "/assets/photos/2022/4/${checksum('a')}" to JPEG + byteArrayOf(1),
            "/assets/photos/2022/4/${checksum('b')}" to JPEG + byteArrayOf(2),
            "/assets/audio/2022/4/${checksum('c')}" to ftyp("M4A "),
        )
        val report = ok(run(doc, members))
        assertEquals(0, report.photosLeftOut)
        val photos = dao.photos().sortedBy { it.position }
        assertEquals(2, photos.size)
        assertEquals(listOf(2.toByte(), 1.toByte()), photos.map { store.read(it.fileName, PhotoVariant.FULL)!!.last() })
    }

    @Test
    fun refusedPhotoCountedEntryStays() = runTest {
        store.refuse = true
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('a'), 1)))
        val report = ok(run(doc, mapOf("p/${checksum('a')}" to JPEG)))
        assertEquals(DaylioImportReport(entries = 1, photosLeftOut = 1), report)
        assertEquals(1, dao.entries().size)
        assertEquals(0, dao.photos().size)
    }

    @Test
    fun oversizedPhotoIsLeftOutNotRead() = runTest {
        val small = DaylioImporter(f.db, f.journal, store, f.clock, photoCap = 64, photosReady = { true })
        val doc =
            document(
                entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1, 2))),
                assets = listOf(DaylioAssetRow(1, checksum('a'), 1), DaylioAssetRow(2, checksum('b'), 1)),
            )
        val (backup, open) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG + ByteArray(10_000), "p/${checksum('b')}" to JPEG))
        val report = ok(small.import(backup, rowsFor(doc), open, walker))
        assertEquals(1, report.photosLeftOut)
        assertEquals(1, store.adds)
        assertTrue(store.largest <= 65)
        assertEquals(1, dao.photos().size)
    }

    @Test
    fun failureMidTransactionWritesNothing() = runTest {
        val trackersBefore = f.trackers.all().first().size
        val doc = document(
            tags = listOf(DaylioTag(10, "brand new", 1, 1, 0)),
            entries = listOf(entry(1, 1_650_000_000_000L, tags = listOf(10)), entry(2, 1_650_100_000_000L, tags = listOf(10))),
        )
        importer.beforeEntry = { index -> if (index == 1) error("boom") }
        val result = run(doc)
        assertIs<DataResult.Error>(result)
        assertEquals(0, dao.entries().size)
        assertEquals(trackersBefore, f.trackers.all().first().size)
    }

    @Test
    fun cancelDuringPhotosWritesNothing() = runTest {
        store.cancel = true
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('a'), 1)))
        assertFailsWith<CancellationException> { run(doc, mapOf("p/${checksum('a')}" to JPEG)) }
        assertEquals(0, dao.entries().size)
    }

    @Test
    fun emptyDaylioEntryImportsWithEmptyNote() = runTest {
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L), entry(2, 1_650_100_000_000L, note = "<p> </p><br>")))
        ok(run(doc))
        assertEquals(listOf("", ""), dao.entries().map { it.text })
    }

    @Test
    fun secondRunIsRefusedBeforePhotos() = runTest {
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('a'), 1)))
        val members = mapOf("p/${checksum('a')}" to JPEG)
        ok(run(doc, members))
        val addsAfterFirst = store.adds
        val (backup, _) = backupOf(doc, members)
        val summary = importer.summarize(backup)
        assertEquals(AppError.ValidationError.DaylioRefused(DaylioProblem.ALREADY_IMPORTED), (summary as DataResult.Error).throwable)
        val second = run(doc, members)
        assertIs<DataResult.Error>(second)
        assertEquals(addsAfterFirst, store.adds)
        assertEquals(1, dao.entries().size)
    }

    @Test
    fun summaryCountsEntriesPhotosAndOthers() = runTest {
        val assets = listOf(DaylioAssetRow(1, checksum('a'), 1), DaylioAssetRow(2, checksum('c'), 2))
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1, 2))), assets = assets)
        val (backup, _) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG, "v/${checksum('c')}" to ftyp("isom")))
        assertEquals(DaylioSummary(entries = 1, photos = 1, others = 1), ok(importer.summarize(backup)))
    }

    @Test
    fun pendingPhotoSwapRefusesBeforeAnything() = runTest {
        val blocked = DaylioImporter(f.db, f.journal, store, f.clock, DAYLIO_PHOTO_CAP, photosReady = { false })
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('a'), 1)))
        val (backup, open) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG))
        val result = blocked.import(backup, rowsFor(doc), open, walker)
        assertEquals(AppError.ValidationError.DaylioRefused(DaylioProblem.PHOTOS_NOT_READY), (result as DataResult.Error).throwable)
        assertEquals(0, store.adds)
        assertEquals(0, dao.entries().size)
    }

    @Test
    fun storeFailureOtherThanRefusalAbortsWithNothingWritten() = runTest {
        val failing = object : PhotoStore by InMemoryPhotoStore() {
            override suspend fun add(bytes: ByteArray): DataResult<StoredPhoto> =
                DataResult.Error(com.lattice.core.data.util.AppError.Unexpected(java.io.IOException("disk full")))
        }
        val importer = DaylioImporter(f.db, f.journal, failing, f.clock)
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('a'), 1)))
        val (backup, open) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG))
        assertIs<DataResult.Error>(importer.import(backup, rowsFor(doc), open, walker))
        assertEquals(0, dao.entries().size)
    }

    /** Only PHOTO_CANT_ADD leaves a photo out: "can't be added right now" stops the import. */
    @Test
    fun aRefusalForNowAbortsWithNothingWritten() = runTest {
        val busy = object : PhotoStore by InMemoryPhotoStore() {
            override suspend fun add(bytes: ByteArray): DataResult<StoredPhoto> =
                DataResult.Error(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD_NOW))
        }
        val importer = DaylioImporter(f.db, f.journal, busy, f.clock)
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))), assets = listOf(DaylioAssetRow(1, checksum('a'), 1)))
        val (backup, open) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG))
        val error = assertIs<DataResult.Error>(importer.import(backup, rowsFor(doc), open, walker))
        assertEquals(AppError.ValidationError.Refused(InputProblem.PHOTO_CANT_ADD_NOW), error.throwable)
        assertEquals(0, dao.entries().size)
    }

    @Test
    fun anAssetUsedTwiceGetsAFileEachTime() = runTest {
        val doc = document(
            entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1, 1)), entry(2, 1_650_100_000_000L, assets = listOf(1))),
            assets = listOf(DaylioAssetRow(1, checksum('a'), 1)),
        )
        val report = ok(run(doc, mapOf("p/${checksum('a')}" to JPEG)))
        assertEquals(0, report.photosLeftOut)
        val photos = dao.photos()
        assertEquals(2, photos.size)
        assertEquals(2, photos.map { it.fileName }.distinct().size)
    }

    @Test
    fun twoAssetRowsWithOneChecksumBothComeIn() = runTest {
        val doc = document(
            entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1, 2))),
            assets = listOf(DaylioAssetRow(1, checksum('a'), 1), DaylioAssetRow(2, checksum('a'), 1)),
        )
        val (backup, open) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG))
        assertEquals(DaylioSummary(entries = 1, photos = 2, others = 0), ok(importer.summarize(backup)))
        val report = ok(importer.import(backup, rowsFor(doc), open, walker))
        assertEquals(0, report.photosLeftOut)
        assertEquals(2, dao.photos().size)
    }

    @Test
    fun photoDataOverTheWriteCapIsRefusedWithNothingWritten() = runTest {
        // One image on six entries: six stored copies. The cap allows two (the store reports what it wrote).
        val copy = JPEG.size.toLong()
        val capped = DaylioImporter(f.db, f.journal, store, f.clock, photoCap = DAYLIO_PHOTO_CAP, photoWriteCap = copy * 2 + 1, photosReady = { true })
        val doc = document(
            entries = (1..6).map { entry(it.toLong(), 1_650_000_000_000L + it * 60_000L, assets = listOf(1)) },
            assets = listOf(DaylioAssetRow(1, checksum('a'), 1)),
        )
        val (backup, open) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG))
        val result = capped.import(backup, rowsFor(doc), open, walker)
        assertEquals(AppError.ValidationError.DaylioRefused(DaylioProblem.TOO_MUCH_PHOTO_DATA), assertIs<DataResult.Error>(result).throwable)
        // Checked before each copy: the third would pass the cap, so only two were written.
        assertEquals(2, store.adds)
        assertEquals(0, dao.entries().size)
        assertEquals(0, dao.photos().size)
    }

    @Test
    fun distinctPhotosOverTheWriteCapAreRefusedToo() = runTest {
        // Each member's first copy has no known size before it is stored: checked after it instead.
        val capped = DaylioImporter(f.db, f.journal, store, f.clock, photoCap = DAYLIO_PHOTO_CAP, photoWriteCap = JPEG.size + 4L, photosReady = { true })
        val doc = document(
            entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1)), entry(2, 1_650_100_000_000L, assets = listOf(2))),
            assets = listOf(DaylioAssetRow(1, checksum('a'), 1), DaylioAssetRow(2, checksum('b'), 1)),
        )
        val (backup, open) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG, "p/${checksum('b')}" to JPEG + byteArrayOf(1)))
        val result = capped.import(backup, rowsFor(doc), open, walker)
        assertEquals(AppError.ValidationError.DaylioRefused(DaylioProblem.TOO_MUCH_PHOTO_DATA), assertIs<DataResult.Error>(result).throwable)
        assertEquals(0, dao.entries().size)
        assertEquals(0, dao.photos().size)
    }

    @Test
    fun photoDataUnderTheWriteCapComesIn() = runTest {
        val copy = JPEG.size.toLong()
        val capped = DaylioImporter(f.db, f.journal, store, f.clock, photoCap = DAYLIO_PHOTO_CAP, photoWriteCap = copy * 3, photosReady = { true })
        val doc = document(
            entries = (1..3).map { entry(it.toLong(), 1_650_000_000_000L + it * 60_000L, assets = listOf(1)) },
            assets = listOf(DaylioAssetRow(1, checksum('a'), 1)),
        )
        val (backup, open) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG))
        val report = ok(capped.import(backup, rowsFor(doc), open, walker))
        assertEquals(DaylioImportReport(entries = 3, photosLeftOut = 0), report)
        assertEquals(3, dao.photos().size)
    }

    @Test
    fun progressEndsAtItsTotalWithSharedAndLeftOutPhotos() = runTest {
        val small = DaylioImporter(f.db, f.journal, store, f.clock, photoCap = 64, photosReady = { true })
        val doc = document(
            entries = listOf(
                entry(1, 1_650_000_000_000L, assets = listOf(1, 2, 3)),
                entry(2, 1_650_100_000_000L, assets = listOf(1, 3)),
            ),
            // 1 and 2 share one member; 3 is too big to read.
            assets = listOf(DaylioAssetRow(1, checksum('a'), 1), DaylioAssetRow(2, checksum('a'), 1), DaylioAssetRow(3, checksum('b'), 1)),
        )
        val (backup, open) = backupOf(doc, mapOf("p/${checksum('a')}" to JPEG, "p/${checksum('b')}" to JPEG + ByteArray(10_000)))
        val seen = mutableListOf<Pair<Int, Int>>()
        val report = ok(small.import(backup, rowsFor(doc), open, walker) { done, total -> seen += done to total })
        val total = seen.first().second
        assertEquals(5, total)
        assertEquals(total to total, seen.last())
        assertTrue(seen.all { it.second == total && it.first <= total })
        assertEquals(seen.map { it.first }.sorted(), seen.map { it.first })
        assertEquals(2, report.photosLeftOut)
    }

    @Test
    fun aLatticeExportAndImportKeepsTheDuplicateRule() = runTest {
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L), entry(2, 1_650_100_000_000L)))
        ok(run(doc))
        // Export from this journal and import into a fresh one: occurred_at stays exact to the millisecond.
        val exported = com.lattice.core.data.backup.BackupCodec.encode(com.lattice.core.data.backup.BackupRepository(f.db, f.clock).snapshot())
        val other = RepoFixture()
        try {
            ok(com.lattice.core.data.backup.BackupRepository(other.db, other.clock).replaceAll(com.lattice.core.data.backup.BackupCodec.decode(exported)))
            val again = DaylioImporter(other.db, other.journal, InMemoryPhotoStore(), other.clock)
            val open = openBytes(zip(doc))
            val result = again.import(readDaylio(open, walker), defaultRows(doc, other.trackers.all().first()), open, walker)
            assertEquals(AppError.ValidationError.DaylioRefused(DaylioProblem.ALREADY_IMPORTED), assertIs<DataResult.Error>(result).throwable)
            assertEquals(2, other.db.backupDao().entries().size)
        } finally {
            other.close()
        }
    }

    @Test
    fun twoActivitiesOnOneCountTrackerCountTwice() = runTest {
        val count = f.trackers.all().first().first { it.kind == com.lattice.core.data.db.TrackerKind.COUNT && !it.archived }
        val doc = document(entries = listOf(entry(1, 1_650_000_000_000L, tags = listOf(10, 11))))
        ok(run(doc) { rows -> rows.map { it.copy(choice = ActivityChoice.ExistingTracker(count.id)) } })
        val events = dao.trackerEvents().filter { it.trackerId == count.id }
        assertEquals(listOf(1.0, 1.0), events.map { it.value })
    }

    @Test
    fun aPhotoMemberMissingOnTheSecondReadRefusesWithNothingWritten() = runTest {
        val doc = document(
            entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1))),
            assets = listOf(DaylioAssetRow(1, checksum('a'), 1)),
        )
        val backup = readDaylio(openBytes(zip(doc, mapOf("p/${checksum('a')}" to JPEG))), walker)
        // The picked file changed between reading and importing: the photo is gone.
        val changed = openBytes(zip(doc))
        val result = importer.import(backup, rowsFor(doc), changed, walker)
        assertEquals(AppError.ValidationError.DaylioRefused(DaylioProblem.DAMAGED), assertIs<DataResult.Error>(result).throwable)
        assertEquals(0, dao.entries().size)
    }

    @Test
    fun otherAttachmentsAreCountedPerMember() = runTest {
        val doc = document(
            entries = listOf(entry(1, 1_650_000_000_000L, assets = listOf(1, 2))),
            assets = listOf(DaylioAssetRow(1, checksum('m'), 2), DaylioAssetRow(2, checksum('m'), 2)),
        )
        val (backup, _) = backupOf(doc, mapOf("a/${checksum('m')}" to ftyp("M4A ")))
        assertEquals(DaylioSummary(entries = 1, photos = 0, others = 1), ok(importer.summarize(backup)))
    }
}

package com.lattice.core.data.backup

import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.inMemoryTestDb
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.Mood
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
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class BackupCodecTest {
    private lateinit var f: RepoFixture
    private val clock get() = f.clock
    private val db get() = f.db
    private lateinit var backup: BackupRepository

    @BeforeTest
    fun setUp() = runTest {
        f = RepoFixture()
        backup = BackupRepository(db, clock)
        seedOneOfEverything(f)
    }

    @AfterTest
    fun tearDown() = f.close()

    /**
     * A check-in with taps, a contact and a note with every token kind; a long entry; a person
     * with 2 handles (renamed, so one alias); an archived person; an archived tracker; a text-made
     * tracker.
     */
    private suspend fun seedOneOfEverything(f: RepoFixture) {
        val sam = ok(f.people.create("Sam", "sam"))
        ok(f.people.rename(sam, "Sam", "sammy"))
        val alex = ok(f.people.create("Alex", "alex"))
        ok(f.people.setArchived(alex, true))
        val walk = f.trackerId("walk")
        val coffee = f.trackerId("coffee")
        val lunch = ok(
            f.journal.saveEntry(
                null,
                EntryDraft(
                    "lunch with @alex +work ~cafe #sauna(20)",
                    Mood(0.5, -1.0),
                    taps = listOf(TrackerTap(walk, null), TrackerTap(coffee, 2.0)),
                    with = listOf(WithPerson(sam, ContactMode.IN_PERSON)),
                ),
            ),
        )
        // As a journal from v0.4.0 holds it: nothing writes this kind any more (#180), and it must keep restoring.
        f.db.useWriterConnection { it.execSQL("UPDATE entries SET kind = 'checkin' WHERE id = $lunch") }
        ok(f.journal.saveEntry(null, EntryDraft("A long day.\n@sam said \"hi\" é ✓ +rest", null, NOON - 3.hours)))
        ok(f.trackers.setArchived(f.trackerId("meds"), true))
    }

    private fun BackupDocument.undated() = copy(exportedAt = Instant.DISTANT_PAST)

    private fun String.bytes() = encodeToByteArray()

    // --- Brief tests ---

    @Test fun roundTripPreservesEverything() = runTest {
        val doc = backup.snapshot()
        // Every table has rows, so the round trip covers all of them.
        assertTrue(doc.entries.size == 2 && doc.trackerEvents.size == 3 && doc.people.size == 2)
        assertTrue(doc.personHandles.size == 3 && doc.contacts.size == 1 && doc.mentions.size == 2)
        assertTrue(doc.contexts.size == 3 && doc.trackers.size == 13)
        val fresh = inMemoryTestDb()
        try {
            val result = BackupRepository(fresh, clock).replaceAll(BackupCodec.decode(BackupCodec.encode(doc)))
            assertIs<DataResult.Success<Unit>>(result)
            assertEquals(doc.undated(), BackupRepository(fresh, clock).snapshot().undated())
        } finally {
            fresh.close()
        }
    }

    @Test fun rejectsFutureVersionWithoutTouchingData() = runTest {
        val before = backup.snapshot()
        val json = BackupCodec.encode(before).decodeToString()
        assertTrue("\"formatVersion\":2" in json)
        val bytes = json.replace("\"formatVersion\":2", "\"formatVersion\":3").bytes()
        assertFailsWith<BackupFormatException> { BackupCodec.decode(bytes) }
        assertEquals(before.entries, backup.snapshot().entries)
    }

    @Test fun onlyFormatsOneAndTwoAreRead() = runTest {
        val json = BackupCodec.encode(backup.snapshot()).decodeToString()
        val current = "\"formatVersion\":$BACKUP_FORMAT_VERSION"
        assertTrue(current in json)
        fun refused(text: String) = assertFailsWith<BackupFormatException> { BackupCodec.decode(text.bytes()) }
        assertEquals(BackupProblem.NO_VERSION, refused(json.replace(current, "\"formatVersion\":0")).problem)
        assertEquals(BackupProblem.NEWER_VERSION, refused(json.replace(current, "\"formatVersion\":3")).problem)
        assertEquals(BackupProblem.DAMAGED, refused(json.replace(",\"photos\":[]", "")).problem)
        // A format 2 file must list the people's photos, even none.
        assertEquals(BackupProblem.DAMAGED, refused(json.replace(",\"personPhotos\":[]", "")).problem)
    }

    @Test fun newerFormatCarriesItsVersion() = runTest {
        val json = BackupCodec.encode(backup.snapshot()).decodeToString()
        val e = assertFailsWith<BackupFormatException> {
            BackupCodec.decode(json.replace("\"formatVersion\":$BACKUP_FORMAT_VERSION", "\"formatVersion\":7").bytes())
        }
        assertEquals(BackupProblem.NEWER_VERSION, e.problem)
        assertEquals(7, e.version)
    }

    @Test fun rejectsOtherApp() = runTest {
        val json = BackupCodec.encode(backup.snapshot()).decodeToString()
        val bytes = json.replace("\"app\":\"lattice\"", "\"app\":\"hangr\"").bytes()
        val e = assertFailsWith<BackupFormatException> { BackupCodec.decode(bytes) }
        assertEquals(BackupProblem.NOT_LATTICE, e.problem)
    }

    @Test fun importIsAtomic() = runTest {
        val before = backup.snapshot()
        val broken = before.copy(
            trackerEvents = before.trackerEvents + before.trackerEvents.first().copy(id = 999, trackerId = 424242), // FK violation
        )
        assertIs<DataResult.Error>(backup.replaceAll(broken))
        assertEquals(before.undated(), backup.snapshot().undated())
    }

    // --- Controller and data-safety coverage ---

    @Test fun insertAfterImportGetsFreshId() = runTest {
        val doc = backup.snapshot()
        // Import into a brand-new database whose sequences are behind the file's ids.
        val bumped = doc.copy(
            entries = doc.entries.map { it.copy(id = it.id + 100) },
            trackerEvents = doc.trackerEvents.map { it.copy(id = it.id + 100, entryId = it.entryId + 100) },
            contacts = doc.contacts.map { it.copy(entryId = it.entryId + 100) },
            mentions = doc.mentions.map { it.copy(entryId = it.entryId + 100) },
            contexts = doc.contexts.map { it.copy(entryId = it.entryId + 100) },
        )
        val fresh = RepoFixture(clock)
        try {
            assertIs<DataResult.Success<Unit>>(BackupRepository(fresh.db, clock).replaceAll(bumped))
            val newEntry = ok(fresh.journal.saveEntry(null, EntryDraft("", Mood(0.0, null), taps = listOf(TrackerTap(fresh.trackerId("walk"), null)))))
            assertTrue(newEntry > bumped.entries.maxOf { it.id }, "new entry id $newEntry collides with imported ids")
            val newPerson = ok(fresh.people.create("Jo", "jo"))
            assertTrue(newPerson > bumped.people.maxOf { it.id })
            val newTracker = fresh.trackers.ensureTags(listOf("brandnew")).getValue("brandnew")
            assertTrue(newTracker > bumped.trackers.maxOf { it.id })
            val after = BackupRepository(fresh.db, clock).snapshot()
            assertTrue(after.trackerEvents.maxOf { it.id } > bumped.trackerEvents.maxOf { it.id })
        } finally {
            fresh.close()
        }
    }

    /** [people] and nothing that points at a person. */
    private fun BackupDocument.withOnlyPeople(vararg people: PersonRow) = copy(
        people = people.toList(), personHandles = emptyList(), contacts = emptyList(), mentions = emptyList(),
        details = emptyList(), dates = emptyList(), gifts = emptyList(), personLabels = emptyList(),
        personLinks = emptyList(), stayInTouch = emptyList(),
    )

    @Test fun aCleanImportResetsTheIdCounters() = runTest {
        // Code scanning alert #2: an import with a huge id raised the counters, and a later clean
        // import kept them there (deletes never lower sqlite_sequence).
        val doc = backup.snapshot()
        val huge = doc.withOnlyPeople(PersonRow(5_000_000, "Big", 1, false))
        assertIs<DataResult.Success<Unit>>(backup.replaceAll(huge))
        val clean = doc.withOnlyPeople(PersonRow(2, "Sam", 1, false))
        assertIs<DataResult.Success<Unit>>(backup.replaceAll(clean))
        assertEquals(3, ok(f.people.create("Jo", "jo")))
    }

    @Test fun anIdPastTheCeilingIsRefused() = runTest {
        val doc = backup.snapshot()
        for (id in listOf(Long.MAX_VALUE, MAX_BACKUP_ID + 1)) {
            val json = BackupCodec.encode(doc.withOnlyPeople(PersonRow(id, "Big", 1, false)))
            assertFailsWith<BackupFormatException> { BackupCodec.decode(json) }
        }
        val atCeiling = BackupCodec.encode(doc.withOnlyPeople(PersonRow(MAX_BACKUP_ID, "Big", 1, false)))
        BackupCodec.decode(atCeiling)
    }

    @Test fun importReplacesEverythingIncludingLaterCheckIns() = runTest {
        val exported = BackupCodec.encode(backup.snapshot())
        ok(f.journal.saveEntry(null, EntryDraft("added after export", Mood(-1.0, null))))
        ok(f.people.create("Later", "later"))
        assertIs<DataResult.Success<Unit>>(backup.replaceAll(BackupCodec.decode(exported)))
        val after = backup.snapshot()
        assertEquals(BackupCodec.decode(exported).undated(), after.undated())
        assertTrue(f.journal.timeline().first().none { it.text == "added after export" })
    }

    @Test fun importReplacesSeedTrackersWithoutReseeding() = runTest {
        val doc = backup.snapshot()
        val only = doc.trackers.filter { it.tag == "walk" || it.tag == "coffee" }
        val small = doc.copy(
            trackers = only,
            trackerEvents = doc.trackerEvents.filter { e -> only.any { it.id == e.trackerId } },
        )
        assertIs<DataResult.Success<Unit>>(backup.replaceAll(small))
        assertEquals(listOf("coffee", "walk"), f.trackers.all().first().map { it.tag }.sorted())
    }

    @Test fun encodesDatabaseValues() = runTest {
        val json = BackupCodec.encode(backup.snapshot()).decodeToString()
        assertTrue(json.startsWith("{\"app\":\"lattice\",\"formatVersion\":2,\"exportedAt\":${NOON.toEpochMilliseconds()}"), json.take(80))
        assertTrue("\"kind\":\"checkin\"" in json)
        assertTrue("\"mode\":\"in_person\"" in json)
        assertTrue("\"localDate\":\"2026-12-04\"" in json)
        assertTrue("\"energy\":null" in json) // nulls are written, not dropped
    }

    @Test fun snapshotIsStampedByTheClock() = runTest {
        assertEquals(NOON, backup.snapshot().exportedAt)
        assertEquals(EntryKind.CHECKIN, backup.snapshot().entries.first().kind)
    }

    @Test fun rejectsUnparseableJson() {
        for (bad in listOf("", "not json", "{", "[]", "null", "\"lattice\"", "{\"app\":\"lattice\"")) {
            assertFailsWith<BackupFormatException>(bad) { BackupCodec.decode(bad.bytes()) }
        }
        assertFailsWith<BackupFormatException> { BackupCodec.decode(byteArrayOf(0xC3.toByte(), 0x28, 0x00)) }
    }

    @Test fun rejectsMissingRequiredFields() = runTest {
        val json = BackupCodec.encode(backup.snapshot()).decodeToString()
        val cases = listOf(
            json.replace("\"app\":\"lattice\",", ""),
            json.replace("\"formatVersion\":2,", ""),
            json.replace(Regex("\"exportedAt\":\\d+,"), ""),
            json.replace(Regex(",\"contexts\":\\[[^]]*]"), ""),
            json.replaceFirst(Regex("\"localDate\":\"[^\"]*\","), ""),
            json.replaceFirst("\"energy\":null,", ""),
        )
        for (case in cases) {
            assertTrue(case != json, "the case did not change the json")
            assertFailsWith<BackupFormatException>(case.take(120)) { BackupCodec.decode(case.bytes()) }
        }
    }

    @Test fun rejectsBadValues() = runTest {
        val json = BackupCodec.encode(backup.snapshot()).decodeToString()
        val cases = listOf(
            json.replace("\"formatVersion\":2", "\"formatVersion\":0"),
            json.replace("\"formatVersion\":2", "\"formatVersion\":\"2\""),
            json.replace("\"kind\":\"checkin\"", "\"kind\":\"dream\""),
            // v0.4.0 refuses a check-in without a mood too; an edit that takes the mood away writes an entry.
            json.replaceFirst("\"valence\":0.5", "\"valence\":null"),
            json.replace("{\"app\":\"lattice\",", "{\"app\":\"lattice\",\"extra\":1,"),
            json.replaceFirst(Regex("\"id\":\\d+"), "\"id\":0"),
            json.replaceFirst(Regex("\"localDate\":\"[^\"]*\""), "\"localDate\":\"yesterday\""),
        )
        for (case in cases) {
            assertTrue(case != json, "the case did not change the json")
            assertFailsWith<BackupFormatException>(case.take(120)) { BackupCodec.decode(case.bytes()) }
        }
    }

    @Test fun aRepeatedTrackerTagIsRefusedBeforeAnyWrite() = runTest {
        val doc = backup.snapshot()
        val copy = doc.trackers.first().let { it.copy(id = 9_000, label = "Again") }
        val e = assertFailsWith<BackupFormatException> { BackupCodec.decode(BackupCodec.encode(doc.copy(trackers = doc.trackers + copy))) }
        assertTrue(e.detail.orEmpty().contains("the tracker tag ${copy.tag} is repeated"), e.detail)
    }

    @Test fun tagsAndHandlesInAnotherCaseAreLowercased() = runTest {
        val doc = backup.snapshot()
        val walk = doc.trackers.single { it.tag == "walk" }
        val sam = doc.personHandles.first()
        val edited = doc.copy(
            trackers = doc.trackers.map { if (it.id == walk.id) it.copy(tag = " Walk ") else it },
            personHandles = doc.personHandles.map { if (it.handle == sam.handle) it.copy(handle = sam.handle.uppercase()) else it },
        )
        val read = BackupCodec.decode(BackupCodec.encode(edited))
        assertEquals("walk", read.trackers.single { it.id == walk.id }.tag)
        assertEquals(sam.handle, read.personHandles.single { it.personId == sam.personId && it.handle == sam.handle }.handle)
        // Text tokens match the restored tracker: the import keeps the check-ins' taps on it.
        assertEquals(DataResult.Success(Unit), backup.replaceAll(read).let { if (it is DataResult.Success) DataResult.Success(Unit) else it })
    }

    @Test fun tagsThatDifferOnlyInCaseAreARepeat() = runTest {
        val doc = backup.snapshot()
        val walk = doc.trackers.single { it.tag == "walk" }
        val twin = walk.copy(id = 9_001, tag = "WALK")
        assertFailsWith<BackupFormatException> { BackupCodec.decode(BackupCodec.encode(doc.copy(trackers = doc.trackers + twin))) }
        val sam = doc.personHandles.first()
        val twinHandle = sam.copy(handle = sam.handle.uppercase(), isPrimary = false)
        assertFailsWith<BackupFormatException> {
            BackupCodec.decode(BackupCodec.encode(doc.copy(personHandles = doc.personHandles + twinHandle)))
        }
    }

    @Test fun aTagTheParserMadeFromADottedCapitalIRestores() = runTest {
        // "İ" lowercases to "i" plus a combining dot (U+0307): a tag Lattice itself writes from text.
        ok(f.journal.saveEntry(null, EntryDraft("Trying #İz today", null, NOON)))
        val doc = backup.snapshot()
        val tag = "i\u0307z"
        assertTrue(doc.trackers.any { it.tag == tag }, doc.trackers.map { it.tag }.toString())
        val read = BackupCodec.decode(BackupCodec.encode(doc))
        assertTrue(read.trackers.any { it.tag == tag })
        assertIs<DataResult.Success<*>>(backup.replaceAll(read))
    }

    @Test fun aTagOrHandleNoTextCanMatchIsRefused() = runTest {
        val doc = backup.snapshot()
        val walk = doc.trackers.single { it.tag == "walk" }
        // A combining mark the parser stops at (only lowercasing's dot after "i" can be in a name).
        for (bad in listOf("", "morning walk", "walk!", "#walk", "a\u034f", "a\u0307", "\u0307i")) {
            val e = assertFailsWith<BackupFormatException>(bad) {
                BackupCodec.decode(BackupCodec.encode(doc.copy(trackers = doc.trackers.map { if (it.id == walk.id) it.copy(tag = bad) else it })))
            }
            assertTrue(e.detail.orEmpty().contains("tracker ${walk.id}"), e.detail)
        }
        val sam = doc.personHandles.first()
        assertFailsWith<BackupFormatException> {
            BackupCodec.decode(
                BackupCodec.encode(
                    doc.copy(
                        personHandles = doc.personHandles.map {
                            if (it.handle ==
                                sam.handle
                            ) {
                                it.copy(handle = "sam smith")
                            } else {
                                it
                            }
                        },
                    ),
                ),
            )
        }
    }

    private suspend fun encodeWithDate(date: PersonDateRow): ByteArray {
        val doc = backup.snapshot()
        return BackupCodec.encode(doc.copy(dates = listOf(date.copy(personId = doc.people.first().id))))
    }

    private val goodDate = PersonDateRow(1, 0, "Birthday", 3, 14, 1990, true, 3, 0)

    @Test fun acceptsValidDate() = runTest {
        assertEquals(1, BackupCodec.decode(encodeWithDate(goodDate)).dates.size)
    }

    @Test fun rejectsFeb30() = runTest {
        val e = assertFailsWith<BackupFormatException> {
            BackupCodec.decode(encodeWithDate(goodDate.copy(month = 2, day = 30)))
        }
        assertTrue("date 1 is invalid" in e.detail.orEmpty(), e.detail)
    }

    @Test fun rejectsOnceDateWithoutYear() = runTest {
        assertFailsWith<BackupFormatException> {
            BackupCodec.decode(encodeWithDate(goodDate.copy(year = null, repeatsYearly = false)))
        }
    }

    @Test fun rejectsEveryWeeksZero() = runTest {
        val doc = backup.snapshot()
        val personId = doc.people.first().id
        for (weeks in listOf(0, 53)) {
            val bytes = BackupCodec.encode(doc.copy(stayInTouch = listOf(StayInTouchRow(personId, weeks, 0))))
            assertFailsWith<BackupFormatException> { BackupCodec.decode(bytes) }
        }
        val ok = BackupCodec.encode(doc.copy(stayInTouch = listOf(StayInTouchRow(personId, 52, 0))))
        assertEquals(1, BackupCodec.decode(ok).stayInTouch.size)
    }

    // --- Format 2: people's photos (#128) ---

    private val nameA = "11111111-2222-3333-4444-555555555555"
    private val nameB = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"

    /**
     * A format 1 file as an older Lattice wrote it, typed out by hand: no `personPhotos`, an entry
     * photo and one person. It must not come from today's encoder.
     */
    private val versionOneJson = """
        {"app":"lattice","formatVersion":1,"exportedAt":1796385600000,
        "entries":[{"id":1,"kind":"entry","occurredAt":1796385600000,"localDate":"2026-12-04","valence":null,"energy":null,"text":"Walk with @sam","createdAt":1796385600000,"updatedAt":1796385600000}],
        "trackers":[],"trackerEvents":[],
        "people":[{"id":1,"displayName":"Sam","createdAt":1796385600000,"archived":false}],
        "personHandles":[{"handle":"sam","personId":1,"isPrimary":true}],
        "contacts":[],"mentions":[{"entryId":1,"personId":1}],"contexts":[],
        "detailCategories":[],"details":[],"dates":[],"gifts":[],"relationshipLabels":[],"personLabels":[],"personLinks":[],"stayInTouch":[],
        "photos":[{"id":1,"entryId":1,"fileName":"$nameA","position":0,"width":640,"height":480,"addedAt":1796385600000}]}
    """.trimIndent().replace("\n", "")

    @Test fun aVersionOneFileImportsWithNoPeoplesPhotos() = runTest {
        val doc = BackupCodec.decode(versionOneJson.bytes())
        assertEquals(2, doc.formatVersion)
        assertEquals(emptyList(), doc.personPhotos)
        assertEquals(listOf(nameA), doc.photos.map { it.fileName })
        assertEquals(listOf("Sam"), doc.people.map { it.displayName })
        // And it restores.
        assertIs<DataResult.Success<Unit>>(backup.replaceAll(doc))
        assertEquals(0, db.photoDao().personPhotoCount())
        assertEquals(1, db.photoDao().count())
    }

    @Test fun aVersionOneFileKeepsEveryOtherCheck() {
        // The old checks still apply to a version 1 file: a photo of a missing entry is damaged.
        val bad = versionOneJson.replace("\"entryId\":1,\"fileName\"", "\"entryId\":9,\"fileName\"")
        assertTrue(bad != versionOneJson)
        assertEquals(BackupProblem.DAMAGED, assertFailsWith<BackupFormatException> { BackupCodec.decode(bad.bytes()) }.problem)
    }

    @Test fun aVersionOneFileWithPeoplesPhotosIsDamaged() {
        // Version 1 never had the field: a file that has it is not what it says it is.
        val json = versionOneJson.replace("\"photos\":[", "\"personPhotos\":[],\"photos\":[")
        assertTrue(json != versionOneJson)
        assertEquals(BackupProblem.DAMAGED, assertFailsWith<BackupFormatException> { BackupCodec.decode(json.bytes()) }.problem)
    }

    @Test fun versionThreeAsksForAnUpdate() = runTest {
        val json = BackupCodec.encode(backup.snapshot()).decodeToString().replace("\"formatVersion\":2", "\"formatVersion\":3")
        val e = assertFailsWith<BackupFormatException> { BackupCodec.decode(json.bytes()) }
        assertEquals(BackupProblem.NEWER_VERSION, e.problem)
        assertEquals(3, e.version)
    }

    private fun withPersonPhotos(vararg rows: PersonPhotoRow, photos: List<PhotoRow>? = null): BackupDocument {
        val doc = BackupDocument(
            exportedAt = NOON,
            entries = listOf(EntryRow(1, EntryKind.ENTRY, 10, "2026-12-04", null, null, "hi", 10, 10)),
            trackers = emptyList(), trackerEvents = emptyList(),
            people = listOf(PersonRow(1, "Sam", 5, false), PersonRow(2, "Alex", 6, false)),
            personHandles = listOf(PersonHandleRow("sam", 1, true), PersonHandleRow("alex", 2, true)),
            contacts = emptyList(), mentions = emptyList(), contexts = emptyList(),
            detailCategories = emptyList(), details = emptyList(), dates = emptyList(), gifts = emptyList(),
            relationshipLabels = emptyList(), personLabels = emptyList(), personLinks = emptyList(), stayInTouch = emptyList(),
            photos = photos ?: emptyList(),
            personPhotos = rows.toList(),
        )
        return doc
    }

    private fun refusedDoc(doc: BackupDocument) =
        assertFailsWith<BackupFormatException> { BackupCodec.decode(BackupCodec.encode(doc)) }

    @Test fun peoplesPhotosDecodeAsWritten() {
        val doc = withPersonPhotos(PersonPhotoRow(1, nameA, 1024, 1024), PersonPhotoRow(2, nameB, 300, 300))
        assertEquals(doc, BackupCodec.decode(BackupCodec.encode(doc)))
    }

    @Test fun aPhotoNameUsedInBothListsIsDamaged() {
        val entryPhoto = PhotoRow(1, 1, nameA, 0, 640, 480, 5)
        val doc = withPersonPhotos(PersonPhotoRow(1, nameA, 1024, 1024), photos = listOf(entryPhoto))
        assertEquals(BackupProblem.DAMAGED, refusedDoc(doc).problem)
        // The same photo under two names is fine.
        BackupCodec.decode(BackupCodec.encode(withPersonPhotos(PersonPhotoRow(1, nameB, 1024, 1024), photos = listOf(entryPhoto))))
    }

    @Test fun twoPhotosForOnePersonAreDamaged() {
        val doc = withPersonPhotos(PersonPhotoRow(1, nameA, 1024, 1024), PersonPhotoRow(1, nameB, 1024, 1024))
        assertEquals(BackupProblem.DAMAGED, refusedDoc(doc).problem)
    }

    @Test fun aPhotoOfAMissingPersonIsDamaged() {
        assertEquals(BackupProblem.DAMAGED, refusedDoc(withPersonPhotos(PersonPhotoRow(9, nameA, 1024, 1024))).problem)
    }

    @Test fun twoPeopleCannotShareOneFile() {
        val doc = withPersonPhotos(PersonPhotoRow(1, nameA, 1024, 1024), PersonPhotoRow(2, nameA, 1024, 1024))
        assertEquals(BackupProblem.DAMAGED, refusedDoc(doc).problem)
    }

    @Test fun aPeoplesPhotoWithABadNameOrSizeIsDamaged() {
        for (bad in listOf(
            PersonPhotoRow(1, "../x", 10, 10),
            PersonPhotoRow(1, nameB.uppercase(), 10, 10),
            PersonPhotoRow(1, nameA, 0, 10),
            PersonPhotoRow(1, nameA, 10, -1),
        )) {
            assertEquals(BackupProblem.DAMAGED, refusedDoc(withPersonPhotos(bad)).problem, bad.toString())
        }
    }

    @Test fun rejectsForeignJsonWithLatticeReason() {
        val e = assertFailsWith<BackupFormatException> {
            BackupCodec.decode("{\"formatVersion\":1,\"items\":[]}".bytes())
        }
        assertEquals(BackupProblem.NOT_LATTICE, e.problem)
    }
}

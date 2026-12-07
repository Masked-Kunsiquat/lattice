package com.lattice.core.data.backup

import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.db.entities.SnoozeEntity
import com.lattice.core.data.repository.NOON
import com.lattice.core.data.repository.RepoFixture
import com.lattice.core.data.repository.ok
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Instant

class BackupRepositoryV2Test {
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

    private val v1Json = """{"app":"lattice","formatVersion":1,"exportedAt":1000,"entries":[],"trackers":[],
        |"trackerEvents":[],"people":[{"id":1,"displayName":"Sam","createdAt":5,"archived":false}],
        |"personHandles":[{"handle":"sam","personId":1,"isPrimary":true}],"contacts":[],"mentions":[],"contexts":[]}""".trimMargin()

    /** A valid v2 document with one row in every new table, built on the seeded built-ins. */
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

    private suspend fun BackupDocument.imported() {
        ok(backup.replaceAll(BackupCodec.decode(BackupCodec.encode(this))))
    }

    @Test fun exportsFormat2() = runTest {
        assertEquals(2, backup.snapshot().formatVersion)
    }

    @Test fun roundTripsEveryV2Table() = runTest {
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

    @Test fun importsV1FileWithEmptyNewTables() = runTest {
        val doc = BackupCodec.decode(v1Json.bytes())
        assertTrue(
            doc.detailCategories.isEmpty() && doc.details.isEmpty() && doc.dates.isEmpty() && doc.gifts.isEmpty() &&
                doc.relationshipLabels.isEmpty() && doc.personLabels.isEmpty() && doc.personLinks.isEmpty() && doc.stayInTouch.isEmpty(),
        )
        ok(backup.replaceAll(doc))
        val after = backup.snapshot()
        assertEquals(listOf("notes", "likes", "dislikes"), after.detailCategories.map { it.builtinKey })
        assertEquals(listOf("family", "friend", "work"), after.relationshipLabels.map { it.builtinKey })
        assertEquals(listOf(0, 1, 2), after.detailCategories.map { it.sortOrder })
    }

    @Test fun upgradedV1DocumentReEncodesAndDecodes() = runTest {
        val doc = BackupCodec.decode(v1Json.bytes())
        assertEquals(2, doc.formatVersion)
        val again = BackupCodec.decode(BackupCodec.encode(doc))
        assertEquals(doc, again)
    }

    @Test fun v1FileContainingANewTableIsRejected() {
        for (key in NEW_KEYS) {
            val bad = v1Json.replace("\"contexts\":[]", "\"contexts\":[],\"$key\":[]")
            assertFailsWith<BackupFormatException>(key) { BackupCodec.decode(bad.bytes()) }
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

    @Test fun v2FileMissingABuiltInGetsItBack() = runTest {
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

    @Test fun rejectsBrokenV2References() = runTest {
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

    @Test fun v2FileMustHaveEveryKey() = runTest {
        val json = BackupCodec.encode(fullDoc()).decodeToString()
        for (key in NEW_KEYS) {
            val cut = json.replace(Regex(",\"$key\":\\[[^]]*]"), "")
            assertTrue(cut != json, key)
            assertFailsWith<BackupFormatException>(key) { BackupCodec.decode(cut.bytes()) }
        }
    }

    private companion object {
        /** The eight lists format 2 added. */
        val NEW_KEYS = listOf(
            "detailCategories", "details", "dates", "gifts", "relationshipLabels", "personLabels", "personLinks", "stayInTouch",
        )
    }
}

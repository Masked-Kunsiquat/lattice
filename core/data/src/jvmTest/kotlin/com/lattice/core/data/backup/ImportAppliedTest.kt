package com.lattice.core.data.backup

import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.repository.RepoFixture
import com.lattice.core.data.repository.ok
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** The photo-free commit check against the real [BackupRepository] (built-ins restored by replaceAll). */
class ImportAppliedTest {
    private lateinit var f: RepoFixture
    private lateinit var backup: BackupRepository

    @BeforeTest
    fun setUp() {
        f = RepoFixture()
        backup = BackupRepository(f.db, f.clock)
    }

    @AfterTest
    fun tearDown() = f.close()

    private val entry = EntryRow(7, EntryKind.ENTRY, 10, "2026-12-04", null, null, "imported", 10, 10)

    /** A file that lacks every built-in category and label (one edited by hand). */
    private suspend fun docWithoutBuiltIns(): BackupDocument {
        val base = backup.snapshot()
        return base.copy(
            entries = listOf(entry),
            detailCategories = listOf(DetailCategoryRow(50, "Gifts they like", null, 7, false)),
            relationshipLabels = listOf(RelationshipLabelRow(60, "Neighbour", null, 9)),
        )
    }

    @Test
    fun rowsReplacedWithRestoredBuiltInsCountAsApplied() = runTest {
        val doc = docWithoutBuiltIns()
        ok(backup.replaceAll(doc))
        assertTrue(importApplied(backup.snapshot(), doc))
    }

    @Test
    fun aFileWithNoCategoriesOrLabelsAtAllCountsAsApplied() = runTest {
        val doc = docWithoutBuiltIns().copy(detailCategories = emptyList(), relationshipLabels = emptyList())
        ok(backup.replaceAll(doc))
        assertTrue(importApplied(backup.snapshot(), doc))
    }

    @Test
    fun peoplesPhotosAreCompared() = runTest {
        val doc = docWithoutBuiltIns().copy(
            people = listOf(PersonRow(1, "Sam", 5, false)),
            personHandles = listOf(PersonHandleRow("sam", 1, true)),
            personPhotos = listOf(PersonPhotoRow(1, "11111111-2222-3333-4444-555555555555", 1024, 1024)),
        )
        ok(backup.replaceAll(doc))
        assertTrue(importApplied(backup.snapshot(), doc))
        // The same rows without the photo: the transaction did not commit what the file holds.
        assertFalse(importApplied(backup.snapshot().copy(personPhotos = emptyList()), doc))
        assertFalse(importApplied(backup.snapshot(), doc.copy(personPhotos = emptyList())))
    }

    @Test
    fun rolledBackRowsDoNotCountAsApplied() = runTest {
        val doc = docWithoutBuiltIns()
        // Nothing was replaced: the seeded journal is still there.
        assertFalse(importApplied(backup.snapshot(), doc))
    }

    @Test
    fun anExtraRowThatIsNotARestoredBuiltInIsNotApplied() = runTest {
        val doc = docWithoutBuiltIns()
        ok(backup.replaceAll(doc))
        val snapshot = backup.snapshot()
        val extraCategory = snapshot.copy(detailCategories = snapshot.detailCategories + DetailCategoryRow(99, "Other", null, 99, false))
        assertFalse(importApplied(extraCategory, doc))
        val extraEntry = snapshot.copy(entries = snapshot.entries + entry.copy(id = 8))
        assertFalse(importApplied(extraEntry, doc))
    }

    @Test
    fun aBuiltInTheFileAlreadyHasMustMatchIt() = runTest {
        val base = backup.snapshot()
        val doc = base.copy(entries = listOf(entry))
        ok(backup.replaceAll(doc))
        assertTrue(importApplied(backup.snapshot(), doc))
        // The file's built-in "notes" stored under another name: not this import's rows.
        val renamed = backup.snapshot().let { s ->
            s.copy(detailCategories = s.detailCategories.map { if (it.builtinKey == "notes") it.copy(name = "Renamed") else it })
        }
        assertFalse(importApplied(renamed, doc))
    }
}

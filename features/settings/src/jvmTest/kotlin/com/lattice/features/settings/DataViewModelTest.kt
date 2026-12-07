package com.lattice.features.settings

import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.backup.BackupCodec
import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.time.FixedAppClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class DataViewModelTest {
    // 03:30 UTC on Dec 5 is still Dec 4 in Chicago: the file name follows the clock's zone.
    private val clock = FixedAppClock(Instant.parse("2026-12-05T03:30:00Z"), TimeZone.of("America/Chicago"))
    private lateinit var db: LatticeDatabase
    private lateinit var journal: JournalRepository
    private lateinit var backup: BackupRepository
    private lateinit var vm: DataViewModel

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        journal = JournalRepository(db, clock, InMemoryPhotoStore())
        backup = BackupRepository(db, clock)
        vm = DataViewModel(backup, clock, FakeAutoBackupSettings())
        await {
            PeopleRepository(db, journal, clock).create("Sam", "sam")
            journal.saveCheckIn(CheckInDraft(Mood(0.5, null), emptyList(), emptyList(), "first"))
        }
    }

    @AfterTest fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun texts(): List<String> = await { journal.timeline().first().map { it.text } }

    @Test fun exportFileNameUsesTheClockDate() {
        assertEquals("lattice-export-2026-12-04.json", vm.exportFileName())
    }

    @Test fun exportWritesTheSnapshot() {
        var written: ByteArray? = null
        vm.export { written = it }
        await { vm.state.first { !it.busy && it.message != null } }
        val doc = BackupCodec.decode(assertNotNull(written))
        assertEquals(listOf("first"), doc.entries.map { it.text })
        assertEquals("Exported 1 entries, 1 people, 12 trackers.", vm.state.value.message)
    }

    @Test fun exportFailureIsReported() {
        vm.export { throw java.io.IOException("disk full") }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertTrue(s.message!!.startsWith("Export failed"), s.message)
    }

    @Test fun badFileIsRefusedAndNothingChanges() {
        vm.import("{\"app\":\"hangr\",\"formatVersion\":1}".encodeToByteArray())
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertNull(s.pendingImport)
        assertTrue("Lattice" in s.message!!, s.message)
        assertEquals(listOf("first"), texts())
    }

    @Test fun unreadableFileIsRefused() {
        vm.importFrom { throw java.io.IOException("gone") }
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertNull(s.pendingImport)
        assertTrue(s.message!!.startsWith("Could not read"), s.message)
    }

    @Test fun importAsksWithCountsThenReplacesOnConfirm() {
        val bytes = BackupCodec.encode(await { backup.snapshot() })
        await { journal.saveCheckIn(CheckInDraft(Mood(-1.0, null), emptyList(), emptyList(), "added later")) }

        vm.import(bytes)
        val preview = assertNotNull(await { vm.state.first { it.pendingImport != null } }.pendingImport)
        assertEquals(ImportPreview(entries = 1, people = 1, trackers = 12), preview)
        assertEquals("Replace everything with: 1 entries, 1 people, 12 trackers?", preview.question)
        assertEquals(setOf("first", "added later"), texts().toSet()) // nothing changed before confirm

        vm.confirmImport()
        assertTrue(await { vm.state.first { it.imported } }.imported)
        assertEquals(listOf("first"), texts())
    }

    @Test fun cancelLeavesDataAlone() {
        val bytes = BackupCodec.encode(await { backup.snapshot() })
        await { journal.saveCheckIn(CheckInDraft(Mood(-1.0, null), emptyList(), emptyList(), "added later")) }
        vm.import(bytes)
        await { vm.state.first { it.pendingImport != null } }
        vm.cancelImport()
        assertNull(vm.state.value.pendingImport)
        assertFalse(vm.state.value.imported)
        assertEquals(setOf("first", "added later"), texts().toSet())
    }

    @Test fun failedReplaceReportsAndKeepsData() {
        val doc = await { backup.snapshot() }
        // A repeated tag passes the codec but fails the database's UNIQUE index mid-import.
        val broken = doc.copy(trackers = doc.trackers + doc.trackers.first().copy(id = 999))
        vm.import(BackupCodec.encode(broken))
        await { vm.state.first { it.pendingImport != null } }
        vm.confirmImport()
        val s = await { vm.state.first { !it.busy && it.message != null } }
        assertFalse(s.imported)
        assertTrue(s.message!!.startsWith("Import failed"), s.message)
        assertEquals(listOf("first"), texts())
    }
}

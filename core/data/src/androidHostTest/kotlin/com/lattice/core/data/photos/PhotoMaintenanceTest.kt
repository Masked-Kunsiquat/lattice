package com.lattice.core.data.photos

import com.lattice.core.data.backup.BackupDocument
import com.lattice.core.data.backup.BackupRows
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

class PhotoMaintenanceTest {
    private val root: File = Files.createTempDirectory("maintenance-test").toFile()
    private val clock = FixedAppClock(Instant.parse("2026-12-06T12:00:00Z"))
    private val files = PhotoFiles(root, clock)
    private val photos = File(root, "photos").apply { mkdirs() }
    private val orphan = "00000000-0000-0000-0000-0000000000aa"
    private val kept = "00000000-0000-0000-0000-0000000000bb"
    private var names: () -> Set<String> = { setOf(kept) }
    private var gate: CompletableDeferred<Unit>? = null
    private val failures = mutableListOf<Throwable>()

    private val rows = object : BackupRows {
        override suspend fun snapshot(): BackupDocument = error("not used")
        override suspend fun replaceAll(doc: BackupDocument): DataResult<Unit> = error("not used")
        override suspend fun photoFileNames(): Set<String> {
            gate?.await()
            return names()
        }
    }
    private val swap = PhotoSwap(root, clock) { rows.photoFileNames() }
    private fun maintenance() = PhotoMaintenance(swap, files, { rows.photoFileNames() }) { failures += it }

    private fun photo(name: String) = File(photos, "$name.img").apply {
        writeBytes(byteArrayOf(1))
        setLastModified(clock.now().toEpochMilliseconds() - 48L * 3600 * 1000)
    }

    @AfterTest fun cleanUp() {
        root.deleteRecursively()
    }

    @Test fun runSweepsFilesNoRowNames() = runTest {
        val a = photo(orphan)
        val b = photo(kept)
        maintenance().run()
        assertFalse(a.exists())
        assertTrue(b.exists())
    }

    @Test fun theSweepKeepsPeoplesPhotos() = runTest {
        // The lookup is BackupRows.photoFileNames, which holds the people's photos too (BackupRepositoryTest
        // checks that against the database). A file older than the grace period that only a person's row
        // names must survive both the start-up sweep and the swap's own check.
        val person = "00000000-0000-0000-0000-0000000000cc"
        names = { setOf(kept, person) }
        val mine = photo(person)
        val thumb = File(photos, "$person.thumb").apply {
            writeBytes(byteArrayOf(2))
            setLastModified(clock.now().toEpochMilliseconds() - 48L * 3600 * 1000)
        }
        val stray = photo(orphan)
        maintenance().run()
        assertTrue(mine.exists() && thumb.exists(), "a person's photo was swept")
        assertFalse(stray.exists())
    }

    @Test fun awaitReadyWaitsForRun() = runTest {
        val m = maintenance()
        gate = CompletableDeferred()
        var released = false
        val waiter = launch {
            m.awaitReady()
            released = true
        }
        val runner = launch { m.run() }
        testScheduler.advanceUntilIdle()
        assertFalse(released)
        gate!!.complete(Unit)
        waiter.join()
        runner.join()
        assertTrue(released)
    }

    @Test fun aFailureIsReportedAndStillReleasesAwaitReady() = runTest {
        val a = photo(orphan)
        names = { throw IllegalStateException("db closed") }
        val m = maintenance()
        m.run()
        m.awaitReady()
        assertEquals(1, failures.size)
        assertIs<IllegalStateException>(failures[0])
        assertTrue(a.exists()) // a failed run sweeps nothing
    }

    @Test fun constructingNeverCallsTheLookup() = runTest {
        var calls = 0
        PhotoMaintenance(swap, files, {
            calls++
            emptySet()
        }) { failures += it }
        assertEquals(0, calls)
    }

    @Test fun aThrowingLookupStillReleasesAwaitReady() = runTest {
        val m = PhotoMaintenance(swap, files, { throw IllegalStateException("key lost") }) { failures += it }
        m.run()
        m.awaitReady()
        assertEquals(1, failures.size)
    }

    @Test fun cancellationStillReleasesAwaitReady() = runTest {
        val m = maintenance()
        gate = CompletableDeferred() // run() blocks in the lookup
        val job = launch { m.run() }
        testScheduler.advanceUntilIdle()
        job.cancel()
        job.join()
        m.awaitReady() // must not hang
        assertTrue(failures.isEmpty())
    }

    @Test fun aFailedRecoveryLeavesTheSwapPending() = runTest {
        // An interrupted import whose rows cannot be read: the swap stays unresolved.
        val staging = File(root, "photos-import-1").apply { mkdirs() }
        File(staging, "$kept.img").writeBytes(byteArrayOf(1))
        File(staging, "$kept.thumb").writeBytes(byteArrayOf(1))
        swap.writeMarker(staging.name)
        names = { throw IllegalStateException("db closed") }
        val m = maintenance()
        m.run()
        m.awaitReady()
        assertTrue(m.hasPendingSwap())

        names = { setOf(kept) }
        val healthy = maintenance()
        healthy.run()
        assertFalse(healthy.hasPendingSwap())
    }

    @Test fun aMoveThatKeepsFailingLeavesTheSwapPendingAndDeletesNothing() = runTest {
        // A committed import's marker; every move onto photos/ fails during start-up recovery.
        val live = photo(orphan)
        val staging = File(root, "photos-import-1").apply { mkdirs() }
        File(staging, "$kept.img").writeBytes(byteArrayOf(2))
        File(staging, "$kept.thumb").writeBytes(byteArrayOf(2))
        val failing = PhotoSwap(root, clock, { rows.photoFileNames() }) { from, to ->
            if (to.name == "photos") false else from.renameTo(to)
        }
        failing.writeMarker(staging.name)
        val m = PhotoMaintenance(failing, files, { rows.photoFileNames() }) { failures += it }
        m.run()
        m.awaitReady()
        assertEquals(1, failures.size)
        assertTrue(m.hasPendingSwap())
        assertTrue(File(staging, "$kept.img").isFile, "the staged photos are kept")
        assertTrue(live.exists() || File(root, "photos-old/${live.name}").exists(), "the live photo is kept")
        assertTrue(File(root, "photos-swap").exists())
    }

    @Test fun runsOncePerProcess() = runTest {
        val m = maintenance()
        m.run()
        photo(orphan)
        m.run()
        assertTrue(File(photos, "$orphan.img").exists())
    }
}

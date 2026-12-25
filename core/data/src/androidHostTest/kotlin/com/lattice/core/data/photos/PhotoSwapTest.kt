package com.lattice.core.data.photos

import com.lattice.core.data.time.FixedAppClock
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

/**
 * Each crash point of an import commit, rebuilt on disk, then [PhotoSwap.recover] run twice (a
 * crash during recovery re-runs it). Old photo: O. Imported photo: N.
 */
class PhotoSwapTest {
    private val root: File = Files.createTempDirectory("swap-test").toFile()
    private var rowNames: Set<String> = setOf(O)
    private val clock = FixedAppClock(Instant.parse("2026-12-06T12:00:00Z"))
    private val swap = PhotoSwap(root, clock) { rowNames }

    private val photos = File(root, "photos")
    private val old = File(root, "photos-old")
    private val marker = File(root, "photos-swap")
    private val staging = File(root, STAGING)

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    /** Writes both files of [name], last modified [ageHours] before the clock (old by default). */
    private fun fill(dir: File, name: String, ageHours: Long = 48) {
        dir.mkdirs()
        val at = clock.now().toEpochMilliseconds() - ageHours * 3600 * 1000
        File(dir, "$name.img").apply {
            writeText("img $name")
            setLastModified(at)
        }
        File(dir, "$name.thumb").apply {
            writeText("thumb $name")
            setLastModified(at)
        }
    }

    private fun names(dir: File): Set<String> = dir.list().orEmpty().toSet()

    private suspend fun recoverTwice() {
        swap.recover()
        swap.recover()
    }

    private fun assertOldState() {
        assertEquals(setOf("$O.img", "$O.thumb"), names(photos))
        assertDone()
    }

    private fun assertNewState() {
        assertEquals(setOf("$N.img", "$N.thumb"), names(photos))
        assertDone()
    }

    private fun assertDone() {
        assertFalse(marker.exists(), "marker left")
        assertFalse(old.exists(), "photos-old left")
        assertFalse(staging.exists(), "staging left")
        assertTrue(root.list().orEmpty().none { it.endsWith(".discard") }, "discard folder left")
    }

    @Test
    fun recoveryFinishesOrUndoesEverySwapStep() = runTest {
        markerOnly()
        cleanUp()
        markerAndStagingBeforeReplaceAll()
        cleanUp()
        afterReplaceAll()
        cleanUp()
        afterPhotosMovedToOld()
        cleanUp()
        afterStagingMovedToPhotos()
    }

    /** The marker names a staging folder that is gone (or was never there): nothing to undo. */
    private suspend fun markerOnly() {
        root.mkdirs()
        fill(photos, O)
        swap.writeMarker(STAGING)
        rowNames = setOf(O)
        recoverTwice()
        assertOldState()
    }

    /** Staged and marked; the rows were not replaced. */
    private suspend fun markerAndStagingBeforeReplaceAll() {
        root.mkdirs()
        fill(photos, O)
        fill(staging, N)
        swap.writeMarker(STAGING)
        rowNames = setOf(O)
        recoverTwice()
        assertOldState()
    }

    /** The rows committed; no folder moved yet. */
    private suspend fun afterReplaceAll() {
        root.mkdirs()
        fill(photos, O)
        fill(staging, N)
        swap.writeMarker(STAGING)
        rowNames = setOf(N)
        recoverTwice()
        assertNewState()
    }

    /** `photos` moved to `photos-old`; staging not moved yet. */
    private suspend fun afterPhotosMovedToOld() {
        root.mkdirs()
        fill(old, O)
        fill(staging, N)
        swap.writeMarker(STAGING)
        rowNames = setOf(N)
        recoverTwice()
        assertNewState()
    }

    /** Staging moved to `photos`; `photos-old` not deleted yet. */
    private suspend fun afterStagingMovedToPhotos() {
        root.mkdirs()
        fill(old, O)
        fill(photos, N)
        swap.writeMarker(STAGING)
        rowNames = setOf(N)
        recoverTwice()
        assertNewState()
    }

    @Test
    fun recoveryNeverInstallsAnEmptyStaging() = runTest {
        // An import without photos: the staging folder is empty, so nothing proves the rows were replaced.
        // photos/ stays; if the rows were replaced, its files are orphans the sweep removes.
        fill(photos, O)
        staging.mkdirs()
        swap.writeMarker(STAGING)
        rowNames = emptySet()
        recoverTwice()
        assertOldState()
    }

    @Test
    fun rowsAddedWhileTheSwapWasPendingStillFinishIt() = runTest {
        // The rows were replaced, then a photo row was added before recovery ran: the staged
        // (fresh, never reused) names are still in the rows, so the import committed.
        fill(photos, O)
        fill(photos, X) // the photo saved during the pending window: its file is in photos/
        fill(staging, N)
        swap.writeMarker(STAGING)
        rowNames = setOf(N, X)
        recoverTwice()
        assertEquals(setOf("$N.img", "$N.thumb", "$X.img", "$X.thumb"), names(photos))
        assertEquals("img $X", File(photos, "$X.img").readText())
        assertDone()
    }

    @Test
    fun aFinishThatStoppedBeforeDeletingPhotosOldKeepsTheRowsFiles() = runTest {
        // Staging already moved in; photos-old still holds O and the pending-window photo X.
        fill(old, O)
        fill(old, X)
        fill(photos, N)
        swap.writeMarker(STAGING)
        rowNames = setOf(N, X)
        recoverTwice()
        assertEquals(setOf("$N.img", "$N.thumb", "$X.img", "$X.thumb"), names(photos))
        assertDone()
    }

    @Test
    fun aRecentlyAddedUnsavedPhotoSurvivesAFinishedSwap() = runTest {
        // D was just added in an editor (no row yet) while the swap was pending; O is an old orphan.
        fill(photos, O)
        fill(photos, D, ageHours = 1)
        fill(staging, N)
        swap.writeMarker(STAGING)
        rowNames = setOf(N)
        recoverTwice()
        assertEquals(setOf("$N.img", "$N.thumb", "$D.img", "$D.thumb"), names(photos))
        assertEquals("img $D", File(photos, "$D.img").readText())
        assertDone()
    }

    @Test
    fun aRetriedSwapKeepsRecentPhotosFromAnEarlierPhotosOld() = runTest {
        // The first swap moved photos/ (O, and D just added unsaved) to photos-old, then an add
        // recreated photos/ with R, so installing the staging failed. The retry must not delete
        // photos-old before keeping D (and R).
        fill(old, O)
        fill(old, D, ageHours = 1)
        fill(photos, R, ageHours = 0)
        fill(staging, N)
        swap.writeMarker(STAGING)
        rowNames = setOf(N)
        recoverTwice()
        assertEquals(setOf("$N.img", "$N.thumb", "$D.img", "$D.thumb", "$R.img", "$R.thumb"), names(photos))
        assertEquals("img $D", File(photos, "$D.img").readText())
        assertDone()
    }

    @Test
    fun aPhotoHalfMovedByAnEarlierPassKeepsItsOtherFile() = runTest {
        // An earlier pass moved D's recent .img back into photos/ and stopped before its .thumb,
        // whose own time is older than the grace period. D is unsaved (no row): decided per photo.
        fill(photos, N)
        fill(old, O)
        val at = clock.now().toEpochMilliseconds()
        File(photos, "$D.img").apply {
            writeText("img $D")
            setLastModified(at - 3600_000)
        }
        File(old, "$D.thumb").apply {
            writeText("thumb $D")
            setLastModified(at - 48 * 3600_000L)
        }
        swap.writeMarker(STAGING) // staging already gone: the swap finished
        rowNames = setOf(N)
        recoverTwice()
        assertEquals(setOf("$N.img", "$N.thumb", "$D.img", "$D.thumb"), names(photos))
        assertDone()
    }

    @Test
    fun aPhotoIsRecentIfEitherOfItsFilesIs() = runTest {
        // Both of D's files are still in photos-old; only the .img is recent.
        fill(photos, N)
        val at = clock.now().toEpochMilliseconds()
        old.mkdirs()
        File(old, "$D.img").apply {
            writeText("img $D")
            setLastModified(at - 3600_000)
        }
        File(old, "$D.thumb").apply {
            writeText("thumb $D")
            setLastModified(at - 48 * 3600_000L)
        }
        swap.writeMarker(STAGING)
        rowNames = setOf(N)
        recoverTwice()
        assertEquals(setOf("$N.img", "$N.thumb", "$D.img", "$D.thumb"), names(photos))
        assertDone()
    }

    @Test
    fun aDirectSwapKeepsFilesTheRowsStillHold() = runTest {
        fill(photos, O)
        fill(photos, X)
        fill(staging, N)
        rowNames = setOf(N, X)
        swap.swap(staging)
        assertEquals(setOf("$N.img", "$N.thumb", "$X.img", "$X.thumb"), names(photos))
        assertFalse(old.exists())
    }

    @Test
    fun stagedNamesTheRowsDoNotHoldAreUndoneEvenIfTheLivePhotosShareThem() = runTest {
        // A rolled-back import must never install its files, whatever their names.
        fill(photos, O)
        File(photos, "$O.img").writeText("live")
        fill(staging, O)
        swap.writeMarker(STAGING)
        rowNames = setOf(X)
        recoverTwice()
        assertEquals("live", File(photos, "$O.img").readText())
        assertDone()
    }

    @Test
    fun anUnmarkedCommittedStagingIsAdoptedWhenTheRowsHoldMoreNames() = runTest {
        fill(photos, O)
        fill(staging, N)
        swap.markCommitting(staging)
        rowNames = setOf(N, X)
        swap.recover()
        swap.recover()
        assertNewState()
    }

    @Test
    fun undoRestoresPhotosOldWhenPhotosIsMissing() = runTest {
        fill(old, O)
        fill(staging, N)
        swap.writeMarker(STAGING)
        rowNames = setOf(O)
        recoverTwice()
        assertOldState()
    }

    @Test
    fun withoutAMarkerRecoveryDeletesLeftoverStaging() = runTest {
        fill(photos, O)
        fill(staging, N)
        File(root, "$STAGING.discard").mkdirs()
        swap.recover()
        assertOldState()
    }

    @Test
    fun anUnmarkedStagingThatMatchesTheRowsIsAdopted() = runTest {
        // The rows were committed but the marker's rename was lost (a power cut).
        fill(photos, O)
        fill(staging, N)
        swap.markCommitting(staging)
        rowNames = setOf(N)
        swap.recover()
        swap.recover()
        assertNewState()
    }

    @Test
    fun aHalfStagedFolderIsNotAdopted() = runTest {
        // A crash while staging (or committing): an .img without its .thumb.
        fill(photos, O)
        fill(staging, N)
        File(staging, "$X.img").writeText("img $X")
        swap.markCommitting(staging)
        rowNames = setOf(N, X)
        swap.recover()
        assertOldState()
    }

    @Test
    fun aStagingFolderNoCommitMarkedIsNotAdopted() = runTest {
        // Complete and matching the rows (a backup of this same journal) but never committed:
        // the app was killed at the confirmation.
        fill(photos, N)
        File(photos, "$N.img").writeText("live")
        fill(staging, N)
        rowNames = setOf(N)
        swap.recover()
        assertEquals("live", File(photos, "$N.img").readText())
        assertDone()
    }

    @Test
    fun anUnmarkedEmptyStagingIsNotAdopted() = runTest {
        fill(photos, O)
        staging.mkdirs()
        rowNames = emptySet()
        swap.recover()
        assertOldState()
    }

    @Test
    fun withoutAMarkerPhotosOldIsRestoredOrDeleted() = runTest {
        fill(old, O)
        swap.recover()
        assertOldState()
        fill(old, N)
        swap.recover()
        assertOldState()
    }

    @Test
    fun swapMovesStagingIntoPlace() = runTest {
        fill(photos, O)
        fill(staging, N)
        rowNames = setOf(N) // the committed rows
        swap.writeMarker(STAGING)
        swap.swap(staging)
        swap.clearMarker()
        assertNewState()
    }

    @Test
    fun anInvalidMarkerTouchesNoFolder() = runTest {
        fill(photos, O)
        marker.writeText("../photos")
        swap.recover()
        assertOldState()
    }

    private companion object {
        const val O = "00000000-0000-0000-0000-000000000001"
        const val N = "00000000-0000-0000-0000-000000000002"
        const val X = "00000000-0000-0000-0000-000000000003"
        const val D = "00000000-0000-0000-0000-000000000004"
        const val R = "00000000-0000-0000-0000-000000000005"
        const val STAGING = "photos-import-1765022400000"
    }
}

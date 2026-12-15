package com.lattice.core.data.daylio

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.photos.PHOTO_CANT_ADD
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.NEW_TRACKER_EMOJI
import com.lattice.core.data.repository.dataCall
import com.lattice.core.data.repository.journalPhotoLock
import com.lattice.core.data.repository.writeTransaction
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

const val DAYLIO_ALREADY_IMPORTED = "This Daylio backup is already in your journal."

/** The largest photo member read for `PhotoStore.add`, which refuses anything bigger anyway. */
const val DAYLIO_PHOTO_CAP: Int = 50 * 1024 * 1024

/**
 * The most photo data one import may write (2 GB, the size a `.daylio` file may have). Each use of
 * an image gets its own stored copy, so a backup that puts one image on many entries could
 * otherwise fill the phone (code scanning alert 3, #78).
 */
const val DAYLIO_PHOTO_WRITE_CAP: Long = DAYLIO_ZIP_CAP

const val DAYLIO_TOO_MUCH_PHOTO_DATA = "This backup has more photo data than Lattice can import."

/** What the confirm dialog counts: entries, image attachments, and other attachments. */
data class DaylioSummary(val entries: Int, val photos: Int, val others: Int)

/** An import's result: entries written, and photos that could not be included. */
data class DaylioImportReport(val entries: Int, val photosLeftOut: Int)

/**
 * Brings a checked [DaylioBackup] into the journal. Photos are stored first (one zip pass, one
 * member in memory at a time); then ONE write transaction, which runs to the end even if the
 * caller is cancelled, writes the new trackers and every check-in. A failure writes nothing; photo
 * files already stored have no rows and are swept as orphans. Logs nothing.
 */
class DaylioImporter internal constructor(
    private val db: LatticeDatabase,
    private val journal: JournalRepository,
    private val photoStore: PhotoStore,
    private val clock: AppClock,
    private val photoCap: Int,
    private val photosReady: suspend () -> Boolean,
    private val photoWriteCap: Long = DAYLIO_PHOTO_WRITE_CAP,
) {
    /**
     * [photosReady] waits for start-up photo recovery and says whether photos can be stored now
     * (Android: no pending photo swap); while they can't, the import is refused rather than
     * bringing every entry in without its photos.
     */
    constructor(
        db: LatticeDatabase,
        journal: JournalRepository,
        photoStore: PhotoStore,
        clock: AppClock,
        photosReady: suspend () -> Boolean = { true },
    ) : this(db, journal, photoStore, clock, DAYLIO_PHOTO_CAP, photosReady)

    /** Test seam: runs inside the transaction before entry [index] is written. */
    internal var beforeEntry: (suspend (index: Int) -> Unit)? = null

    /** The counts for the confirm dialog, or [DAYLIO_ALREADY_IMPORTED] when any entry is already here. */
    suspend fun summarize(backup: DaylioBackup): DataResult<DaylioSummary> = dataCall {
        refuseDuplicates(backup)
        val used = usedAssets(backup)
        val uses = assetUses(backup)
        DaylioSummary(
            entries = backup.document.dayEntries.size,
            photos = used.filter { it.kind == AssetKind.IMAGE }.sumOf { uses[it.id] ?: 0 },
            // Per zip member: saveOtherAttachments writes each member once.
            others = used.filter { it.kind == AssetKind.OTHER }.distinctBy { it.path }.size,
        )
    }

    suspend fun import(
        backup: DaylioBackup,
        rows: List<ActivityRow>,
        open: OpenFile,
        zip: ZipWalker,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): DataResult<DaylioImportReport> = dataCall {
        refuseDuplicates(backup)
        val images = usedAssets(backup).filter { it.kind == AssetKind.IMAGE }
        if (images.isNotEmpty() && !photosReady()) throw AppError.ValidationError.InvalidInput(PHOTOS_NOT_READY)
        // One file per use: entry_photos.file_name is unique, so an asset two entries share (or two
        // asset rows with one checksum) is stored once for each.
        val uses = assetUses(backup)
        val total = images.sumOf { uses[it.id] ?: 0 }
        val byPath = images.groupBy { it.path }
        val stored = HashMap<Long, ArrayDeque<PhotoRef>>()
        var done = 0
        var photoBytes = 0L
        onProgress(0, total)
        try {
            open { source ->
                zip.walk(source) { path, member ->
                val assets = byPath[path]?.filter { it.id !in stored } ?: return@walk
                if (assets.isEmpty()) return@walk
                val bytes = member.readUpTo(photoCap)
                // What a copy of this member takes on disk, once the first one is stored.
                var perCopy = 0L
                for (asset in assets) {
                    val refs = ArrayDeque<PhotoRef>()
                    repeat(uses[asset.id] ?: 0) {
                        if (bytes != null) {
                            // Checked before each copy of a member whose copy size is known, and after
                            // every copy (a member's first has no size until it is stored), so the rows
                            // never commit over the cap. Copies already stored have no rows: the sweep
                            // removes them, and at most one copy goes past the cap first.
                            if (photoBytes + perCopy > photoWriteCap) throw AppError.ValidationError.InvalidInput(DAYLIO_TOO_MUCH_PHOTO_DATA)
                            storeOne(bytes)?.let { (ref, size) ->
                                refs.addLast(ref)
                                photoBytes += size
                                perCopy = size
                            }
                            if (photoBytes > photoWriteCap) throw AppError.ValidationError.InvalidInput(DAYLIO_TOO_MUCH_PHOTO_DATA)
                        }
                        onProgress(++done, total)
                    }
                    stored[asset.id] = refs
                }
                }
            }
        } catch (e: DaylioFormatException) {
            // The file changed or broke since it was read: a user-facing message, nothing written.
            throw AppError.ValidationError.InvalidInput(e.message ?: DAYLIO_DAMAGED)
        }
        // A photo member the first read found and this one didn't: the file changed. Refuse rather
        // than commit entries without their photos (a corrected retry would then be a duplicate).
        if (images.any { it.id !in stored }) throw AppError.ValidationError.InvalidInput(DAYLIO_DAMAGED)
        val leftOut = total - stored.values.sumOf { it.size } // before the transaction takes them
        val written = withContext(NonCancellable) {
            journalPhotoLock.withLock { db.writeTransaction { writeAll(backup, rows, stored) } }
        }
        DaylioImportReport(entries = written, photosLeftOut = leftOut)
    }

    /**
     * Stores one copy: its ref and the bytes it took. Null when the store refuses the photo for good ([PHOTO_CANT_ADD]: too big or
     * undecodable), which leaves it out; any other error (a full disk, a key failure, a swap that
     * started) aborts the import before its transaction, so nothing is half-imported.
     */
    private suspend fun storeOne(bytes: ByteArray): Pair<PhotoRef, Long>? = when (val result = photoStore.add(bytes)) {
        is DataResult.Success -> PhotoRef(result.data.fileName, result.data.width, result.data.height) to result.data.storedBytes
        is DataResult.Error -> {
            val e = result.throwable
            if (e is AppError.ValidationError.InvalidInput && e.message == PHOTO_CANT_ADD) null else throw e
        }
        DataResult.Loading -> error("PhotoStore.add returned Loading")
    }

    private suspend fun writeAll(backup: DaylioBackup, rows: List<ActivityRow>, stored: Map<Long, ArrayDeque<PhotoRef>>): Int {
        refuseDuplicates(backup)
        val nowMs = clock.now().toEpochMilliseconds()
        val dao = db.trackerDao()
        val existing = dao.getAll()
        val kinds = existing.associate { it.id to it.kind }
        val sleepId = sleepTracker(existing)?.id
        var order = dao.maxBoardOrder() ?: -1
        val newIds = HashMap<Long, Long>()
        for ((tagId, tag) in newTrackerTags(rows, existing.mapTo(HashSet()) { it.tag })) {
            val row = rows.first { it.tagId == tagId }
            newIds[tagId] = dao.insert(
                TrackerEntity(
                    tag = tag,
                    label = row.newTrackerLabel(),
                    emoji = NEW_TRACKER_EMOJI,
                    kind = TrackerKind.TOGGLE,
                    onBoard = false,
                    boardOrder = ++order,
                    archived = row.archived,
                ),
            )
        }
        val byTag = rows.associateBy { it.tagId }
        val moods = backup.document.customMoods.associateBy { it.id }
        val entries = backup.document.dayEntries.sortedBy { it.datetime }
        entries.forEachIndexed { index, e ->
            beforeEntry?.invoke(index)
            val taps = ArrayList<TrackerTap>()
            val tokens = ArrayList<String>()
            for (tagId in e.tags.distinct()) {
                val row = byTag[tagId] ?: continue
                when (val c = row.choice) {
                    is ActivityChoice.ExistingTracker ->
                        taps += TrackerTap(c.trackerId, if (kinds[c.trackerId] == TrackerKind.COUNT) 1.0 else null)
                    ActivityChoice.NewTracker -> taps += TrackerTap(newIds.getValue(tagId), null)
                    is ActivityChoice.SleepHours ->
                        taps += TrackerTap(sleepId ?: throw AppError.ValidationError.InvalidInput(SLEEP_MISSING), c.hours)
                    ActivityChoice.Place -> tokens += "~" + tokenName(row.name)
                    ActivityChoice.Context -> tokens += "+" + tokenName(row.name)
                    ActivityChoice.Skip -> Unit
                }
            }
            journal.insertImportedCheckIn(
                occurredAtMs = e.datetime,
                localDate = e.localDate,
                mood = Mood(moods.getValue(e.mood).face().valence, null),
                note = importedNote(e.noteTitle, e.note, tokens.distinct()),
                // A toggle records presence once; a count gets 1 for each activity mapped to it.
                taps = taps.filter { kinds[it.trackerId] == TrackerKind.COUNT } +
                    taps.filter { kinds[it.trackerId] != TrackerKind.COUNT }.distinctBy { it.trackerId },
                photos = e.assets.distinct().mapNotNull { stored[it]?.removeFirstOrNull() },
                nowMs = nowMs,
            )
        }
        return entries.size
    }

    private suspend fun refuseDuplicates(backup: DaylioBackup) {
        if (journal.countOccurredAt(backup.document.dayEntries.map { it.datetime }) > 0) {
            throw AppError.ValidationError.InvalidInput(DAYLIO_ALREADY_IMPORTED)
        }
    }

    /** How many entries use each asset (an entry listing it twice counts once). */
    private fun assetUses(backup: DaylioBackup): Map<Long, Int> =
        backup.document.dayEntries.flatMap { it.assets.distinct() }.groupingBy { it }.eachCount()

    /** The assets some entry uses, each once. */
    private fun usedAssets(backup: DaylioBackup): List<DaylioAsset> =
        backup.document.dayEntries.flatMap { it.assets }.distinct().mapNotNull { backup.assets[it] }

    private companion object {
        const val PHOTOS_NOT_READY = "Some photos are still being restored. Restart Lattice to try again."

        const val SLEEP_MISSING = "The Sleep tracker is missing or archived. Restore it, or map those activities another way."
    }
}

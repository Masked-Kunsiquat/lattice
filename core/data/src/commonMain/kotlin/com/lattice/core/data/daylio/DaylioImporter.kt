package com.lattice.core.data.daylio

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.TrackerTap
import com.lattice.core.data.mood.Mood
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
        DaylioSummary(
            entries = backup.document.dayEntries.size,
            photos = used.count { it.kind == AssetKind.IMAGE },
            others = used.count { it.kind == AssetKind.OTHER },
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
        val byPath = images.associateBy { it.path }
        val stored = HashMap<Long, PhotoRef>()
        var done = 0
        onProgress(0, images.size)
        try {
            open { source ->
                zip.walk(source) { path, member ->
                val asset = byPath[path] ?: return@walk
                if (asset.id in stored) return@walk
                val bytes = member.readUpTo(photoCap)
                if (bytes != null) {
                    val result = photoStore.add(bytes)
                    if (result is DataResult.Success) {
                        stored[asset.id] = PhotoRef(result.data.fileName, result.data.width, result.data.height)
                    }
                }
                onProgress(++done, images.size)
                }
            }
        } catch (e: DaylioFormatException) {
            // The file changed or broke since it was read: a user-facing message, nothing written.
            throw AppError.ValidationError.InvalidInput(e.message ?: DAYLIO_DAMAGED)
        }
        val written = withContext(NonCancellable) {
            journalPhotoLock.withLock { db.writeTransaction { writeAll(backup, rows, stored) } }
        }
        DaylioImportReport(entries = written, photosLeftOut = images.size - stored.size)
    }

    private suspend fun writeAll(backup: DaylioBackup, rows: List<ActivityRow>, stored: Map<Long, PhotoRef>): Int {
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
                taps = taps.distinctBy { it.trackerId },
                photos = e.assets.mapNotNull { stored[it] },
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

    /** The assets some entry uses, each once. */
    private fun usedAssets(backup: DaylioBackup): List<DaylioAsset> =
        backup.document.dayEntries.flatMap { it.assets }.distinct().mapNotNull { backup.assets[it] }

    private companion object {
        const val PHOTOS_NOT_READY = "Some photos are still being restored. Restart Lattice to try again."

        const val SLEEP_MISSING = "The Sleep tracker is missing or archived. Restore it, or map those activities another way."
    }
}

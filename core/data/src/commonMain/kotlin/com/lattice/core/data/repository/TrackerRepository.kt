package com.lattice.core.data.repository

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlinx.coroutines.flow.Flow

/** Trackers. Archiving hides a tracker from the board; its events keep resolving in history. */
@MustUseReturnValues
class TrackerRepository(private val db: LatticeDatabase) {
    private val dao = db.trackerDao()

    /** Trackers with `on_board` set and not archived, by `board_order`. */
    fun board(): Flow<List<TrackerEntity>> = dao.observeBoard()

    /** Every tracker, archived and off-board included, by `board_order`. */
    fun all(): Flow<List<TrackerEntity>> = dao.observeAll()

    /**
     * Inserts [t] when its id is 0, else updates it, and returns the row id. The tag is trimmed and
     * lowercased and must be letters, digits or `_` (what the parser can match) and not held by
     * another tracker; the label must not be blank. Those failures are
     * [AppError.ValidationError.Refused] (a duplicate tag is [AppError.ValidationError.TagTaken]); an unknown non-zero id is [AppError.DatabaseError.NotFound].
     */
    suspend fun upsert(t: TrackerEntity): DataResult<Long> = dataCall {
        val tag = t.tag.trim().lowercase()
        if (!isTokenName(tag)) {
            throw AppError.ValidationError.Refused(InputProblem.TRACKER_TAG_INVALID)
        }
        if (t.label.isBlank()) throw AppError.ValidationError.Refused(InputProblem.TRACKER_LABEL_BLANK)
        val row = t.copy(tag = tag)
        db.writeTransaction {
            val holder = dao.getByTag(tag)
            if (holder != null && holder.id != row.id) {
                throw AppError.ValidationError.TagTaken(tag)
            }
            if (row.id == 0L) {
                dao.insert(row)
            } else {
                if (dao.update(row) == 0) throw AppError.DatabaseError.NotFound()
                row.id
            }
        }
    }

    /** Sets `board_order` to each id's index in [ids], atomically. An id with no tracker is skipped: the rest keep their order. */
    suspend fun reorder(ids: List<Long>): DataResult<Unit> = dataCall {
        db.writeTransaction {
            ids.forEachIndexed { index, id -> dao.setBoardOrder(id, index) }
        }
    }

    suspend fun setArchived(id: Long, archived: Boolean): DataResult<Unit> = dataCall {
        if (dao.setArchived(id, archived) == 0) throw AppError.DatabaseError.NotFound()
    }

    /**
     * Returns the id of each tag (keys lowercased), creating unknown ones off the board as
     * `toggle`, or as `value` when the tag is in [valued] (a value was written with it).
     */
    internal suspend fun ensureTags(tags: Collection<String>, valued: Set<String> = emptySet()): Map<String, Long> =
        db.writeTransaction { ensureTrackerTags(dao, tags, valued) }
}

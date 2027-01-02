package com.lattice.core.data.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import com.lattice.core.data.db.entities.EntryMeaningEntity
import kotlinx.coroutines.flow.Flow

/** Which text an entry's numbers were made from. */
data class ReadEntryRow(@ColumnInfo(name = "entry_id") val entryId: Long, @ColumnInfo(name = "text_hash") val textHash: Long)

/** What entries mean (#73). */
@Dao
interface MeaningDao {
    @Query("SELECT entry_id, text_hash FROM entry_meanings WHERE model = :model")
    fun read(model: String): Flow<List<ReadEntryRow>>

    /** Nothing is written for an entry that was deleted, or whose [text] as stored is another one by now. */
    @Query(
        "INSERT OR REPLACE INTO entry_meanings (entry_id, model, text_hash, numbers) " +
            "SELECT :entryId, :model, :textHash, :numbers WHERE EXISTS (SELECT 1 FROM entries WHERE id = :entryId AND text = :text)",
    )
    suspend fun put(entryId: Long, text: String, model: String, textHash: Long, numbers: ByteArray)

    /** An entry's text changed: what the old one meant goes at once, not when the new one is read. */
    @Query("DELETE FROM entry_meanings WHERE entry_id = :entryId")
    suspend fun forget(entryId: Long)

    @Query("SELECT EXISTS (SELECT 1 FROM entry_meanings WHERE model = :model)")
    suspend fun isAnyReady(model: String): Boolean

    /** The texts of these entries, in no order; an entry without one is left out. */
    @Query("SELECT id, local_date, created_at, text FROM entries WHERE id IN (:ids) AND text != ''")
    suspend fun texts(ids: List<Long>): List<EntryTextRow>

    /** A page of them by entry, after [after]: all at once would be many megabytes. */
    @Query("SELECT * FROM entry_meanings WHERE model = :model AND entry_id > :after ORDER BY entry_id LIMIT :limit")
    suspend fun page(model: String, after: Long, limit: Int): List<EntryMeaningEntity>
}

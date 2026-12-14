package com.lattice.core.data.db.dao

import com.lattice.core.data.db.EntryKind
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.lattice.core.data.db.entities.EntryContactEntity
import com.lattice.core.data.db.entities.EntryContextEntity
import com.lattice.core.data.db.entities.EntryEntity
import com.lattice.core.data.db.entities.EntryMentionEntity
import com.lattice.core.data.db.entities.EntryWithRelations
import com.lattice.core.data.db.entities.TrackerEventEntity
import kotlinx.coroutines.flow.Flow

/** One tracker event and when its entry happened, for a day's totals. */
data class DayEventRow(
    @ColumnInfo(name = "tracker_id") val trackerId: Long,
    val value: Double?,
)

@Dao
interface JournalDao {
    /** Every tracker event on entries dated [localDate] (`yyyy-MM-dd`), oldest entry first. */
    @Query(
        "SELECT ev.tracker_id, ev.value FROM tracker_events ev JOIN entries en ON en.id = ev.entry_id " +
            "WHERE en.local_date = :localDate ORDER BY en.occurred_at, en.id, ev.id",
    )
    fun eventsOnDate(localDate: String): Flow<List<DayEventRow>>

    /** Entries of [kind] with exactly [text], created at or after [sinceMs], newest first. */
    @Query("SELECT * FROM entries WHERE created_at >= :sinceMs AND kind = :kind AND text = :text ORDER BY id DESC")
    suspend fun createdSince(sinceMs: Long, kind: EntryKind, text: String): List<EntryEntity>

    @Insert
    suspend fun insertEntry(entry: EntryEntity): Long

    @Query("SELECT COUNT(*) FROM entries WHERE occurred_at IN (:epochMs)")
    suspend fun countAt(epochMs: List<Long>): Int

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun getEntry(id: Long): EntryEntity?

    @Update
    suspend fun updateEntry(entry: EntryEntity)

    /** Returns the number of rows deleted. Events, contacts, mentions and contexts cascade. */
    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun deleteEntry(id: Long): Int

    @Query("SELECT COUNT(*) FROM entries WHERE local_date = :localDate")
    suspend fun countOnDate(localDate: String): Int

    @Insert
    suspend fun insertEvents(events: List<TrackerEventEntity>)

    @Query("DELETE FROM tracker_events WHERE entry_id = :entryId AND source = 'text'")
    suspend fun deleteTextEvents(entryId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertContacts(contacts: List<EntryContactEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMentions(mentions: List<EntryMentionEntity>)

    @Query("DELETE FROM entry_mentions WHERE entry_id = :entryId")
    suspend fun deleteMentions(entryId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertContexts(contexts: List<EntryContextEntity>)

    @Query("DELETE FROM entry_contexts WHERE entry_id = :entryId")
    suspend fun deleteContexts(entryId: Long)

    /** Entries whose text matches [pattern] (a LIKE pattern escaped with `\`). */
    @Query("SELECT * FROM entries WHERE text LIKE :pattern ESCAPE '\\'")
    suspend fun entriesWithTextLike(pattern: String): List<EntryEntity>

    @Transaction
    @Query("SELECT * FROM entries ORDER BY occurred_at DESC, id DESC")
    fun timeline(): Flow<List<EntryWithRelations>>

    @Transaction
    @Query("SELECT * FROM entries WHERE id = :id")
    fun item(id: Long): Flow<EntryWithRelations?>

    @Transaction
    @Query(
        "SELECT * FROM entries WHERE id IN (SELECT entry_id FROM entry_contacts WHERE person_id = :personId) " +
            "ORDER BY occurred_at DESC, id DESC",
    )
    fun withHistory(personId: Long): Flow<List<EntryWithRelations>>

    @Transaction
    @Query(
        "SELECT * FROM entries WHERE id IN (SELECT entry_id FROM entry_mentions WHERE person_id = :personId) " +
            "ORDER BY occurred_at DESC, id DESC",
    )
    fun mentionedIn(personId: Long): Flow<List<EntryWithRelations>>
}

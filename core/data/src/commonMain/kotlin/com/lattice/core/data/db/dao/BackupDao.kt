package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.lattice.core.data.db.entities.EntryContactEntity
import com.lattice.core.data.db.entities.EntryContextEntity
import com.lattice.core.data.db.entities.EntryEntity
import com.lattice.core.data.db.entities.EntryMentionEntity
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.PersonHandleEntity
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.db.entities.TrackerEventEntity

/**
 * Whole-table reads, deletes and id-preserving inserts for export and import. Call it only inside
 * one transaction (BackupRepository does). Inserts abort on any conflict: a bad row must fail the
 * import, never be skipped or replace another.
 */
@Dao
interface BackupDao {
    // --- Reads, each in primary-key order so a snapshot is deterministic ---

    @Query("SELECT * FROM entries ORDER BY id")
    suspend fun entries(): List<EntryEntity>

    @Query("SELECT * FROM trackers ORDER BY id")
    suspend fun trackers(): List<TrackerEntity>

    @Query("SELECT * FROM tracker_events ORDER BY id")
    suspend fun trackerEvents(): List<TrackerEventEntity>

    @Query("SELECT * FROM people ORDER BY id")
    suspend fun people(): List<PersonEntity>

    @Query("SELECT * FROM person_handles ORDER BY handle")
    suspend fun personHandles(): List<PersonHandleEntity>

    @Query("SELECT * FROM entry_contacts ORDER BY entry_id, person_id")
    suspend fun contacts(): List<EntryContactEntity>

    @Query("SELECT * FROM entry_mentions ORDER BY entry_id, person_id")
    suspend fun mentions(): List<EntryMentionEntity>

    @Query("SELECT * FROM entry_contexts ORDER BY entry_id, kind, value")
    suspend fun contexts(): List<EntryContextEntity>

    // --- Deletes (children first; see BackupRepository.replaceAll) ---

    @Query("DELETE FROM entry_contexts")
    suspend fun deleteContexts()

    @Query("DELETE FROM entry_mentions")
    suspend fun deleteMentions()

    @Query("DELETE FROM entry_contacts")
    suspend fun deleteContacts()

    @Query("DELETE FROM person_handles")
    suspend fun deletePersonHandles()

    @Query("DELETE FROM tracker_events")
    suspend fun deleteTrackerEvents()

    @Query("DELETE FROM people")
    suspend fun deletePeople()

    @Query("DELETE FROM trackers")
    suspend fun deleteTrackers()

    @Query("DELETE FROM entries")
    suspend fun deleteEntries()

    // --- Inserts with the given ids (parents first) ---

    @Insert suspend fun insertEntries(rows: List<EntryEntity>)
    @Insert suspend fun insertTrackers(rows: List<TrackerEntity>)
    @Insert suspend fun insertTrackerEvents(rows: List<TrackerEventEntity>)
    @Insert suspend fun insertPeople(rows: List<PersonEntity>)
    @Insert suspend fun insertPersonHandles(rows: List<PersonHandleEntity>)
    @Insert suspend fun insertContacts(rows: List<EntryContactEntity>)
    @Insert suspend fun insertMentions(rows: List<EntryMentionEntity>)
    @Insert suspend fun insertContexts(rows: List<EntryContextEntity>)
}

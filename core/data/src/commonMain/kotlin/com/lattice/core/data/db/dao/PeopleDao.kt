package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.PersonHandleEntity
import com.lattice.core.data.db.entities.PersonSummaryRow
import com.lattice.core.data.db.entities.PersonWithHandles
import kotlinx.coroutines.flow.Flow

@Dao
interface PeopleDao {
    @Insert
    suspend fun insertPerson(person: PersonEntity): Long

    @Query("SELECT * FROM people WHERE id = :id")
    suspend fun getPerson(id: Long): PersonEntity?

    @Update
    suspend fun updatePerson(person: PersonEntity)

    /** Returns the number of rows deleted. Handles, contacts and mentions cascade. */
    @Query("DELETE FROM people WHERE id = :id")
    suspend fun deletePerson(id: Long): Int

    @Query("UPDATE people SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean): Int

    @Query("SELECT * FROM person_handles WHERE handle = :handle")
    suspend fun getHandle(handle: String): PersonHandleEntity?

    @Query("SELECT * FROM person_handles WHERE handle IN (:handles)")
    suspend fun getHandles(handles: List<String>): List<PersonHandleEntity>

    /** Fails (ABORT) if the handle exists. */
    @Insert
    suspend fun insertHandle(handle: PersonHandleEntity)

    /** For rename only: rewrites a handle row the same person already holds. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceOwnHandle(handle: PersonHandleEntity)

    @Query("UPDATE person_handles SET is_primary = 0 WHERE person_id = :personId")
    suspend fun clearPrimary(personId: Long)

    @Transaction
    @Query("SELECT * FROM people WHERE id = :id")
    fun personWithHandles(id: Long): Flow<PersonWithHandles?>

    /** Every person, archived included (only those holding [labelId] when it is set): most recent contact first, never-contacted last, then name. */
    @Query(
        "SELECT p.id AS id, p.display_name AS displayName, p.archived AS archived, " +
            "COALESCE((SELECT h.handle FROM person_handles h WHERE h.person_id = p.id AND h.is_primary = 1), '') AS handle, " +
            "(SELECT MAX(e.local_date) FROM entry_contacts c JOIN entries e ON e.id = c.entry_id " +
            "WHERE c.person_id = p.id) AS lastWith " +
            "FROM people p " +
            "WHERE :labelId IS NULL OR EXISTS (SELECT 1 FROM person_labels pl WHERE pl.person_id = p.id AND pl.label_id = :labelId) " +
            "ORDER BY lastWith IS NULL, lastWith DESC, p.display_name COLLATE NOCASE, p.id",
    )
    fun summaries(labelId: Long?): Flow<List<PersonSummaryRow>>
}

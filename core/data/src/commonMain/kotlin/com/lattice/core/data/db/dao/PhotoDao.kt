package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import com.lattice.core.data.db.entities.EntryPhotoEntity
import com.lattice.core.data.db.entities.PersonPhotoEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {
    @Insert
    suspend fun insertAll(rows: List<EntryPhotoEntity>)

    @Query("SELECT * FROM entry_photos WHERE entry_id = :entryId ORDER BY position")
    suspend fun forEntry(entryId: Long): List<EntryPhotoEntity>

    @Query("DELETE FROM entry_photos WHERE entry_id = :entryId")
    suspend fun deleteForEntry(entryId: Long)

    /**
     * Every photo file any row names, entries' and people's: the one answer to "is this file in
     * use?" that deleting, the sweep, import and start-up recovery all ask.
     */
    @Query("SELECT file_name FROM entry_photos UNION ALL SELECT file_name FROM person_photos")
    suspend fun allFileNames(): List<String>

    /** How many photo rows exist, entries' and people's. */
    @Query("SELECT (SELECT COUNT(*) FROM entry_photos) + (SELECT COUNT(*) FROM person_photos)")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM entry_photos")
    suspend fun entryPhotoCount(): Int

    @Query("SELECT COUNT(*) FROM person_photos")
    suspend fun personPhotoCount(): Int

    @Query("SELECT * FROM person_photos")
    fun personPhotos(): Flow<List<PersonPhotoEntity>>

    @Query("SELECT * FROM person_photos WHERE person_id = :personId")
    suspend fun personPhoto(personId: Long): PersonPhotoEntity?

    @Upsert
    suspend fun putPersonPhoto(row: PersonPhotoEntity)

    @Query("DELETE FROM person_photos WHERE person_id = :personId")
    suspend fun deletePersonPhoto(personId: Long): Int

    @Query("SELECT * FROM entry_photos ORDER BY id")
    suspend fun all(): List<EntryPhotoEntity>
}

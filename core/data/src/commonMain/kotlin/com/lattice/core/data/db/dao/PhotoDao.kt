package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.lattice.core.data.db.entities.EntryPhotoEntity

@Dao
interface PhotoDao {
    @Insert
    suspend fun insertAll(rows: List<EntryPhotoEntity>)

    @Query("SELECT * FROM entry_photos WHERE entry_id = :entryId ORDER BY position")
    suspend fun forEntry(entryId: Long): List<EntryPhotoEntity>

    @Query("DELETE FROM entry_photos WHERE entry_id = :entryId")
    suspend fun deleteForEntry(entryId: Long)

    @Query("SELECT file_name FROM entry_photos")
    suspend fun allFileNames(): List<String>

    @Query("SELECT COUNT(*) FROM entry_photos")
    suspend fun count(): Int

    @Query("SELECT * FROM entry_photos ORDER BY id")
    suspend fun all(): List<EntryPhotoEntity>
}

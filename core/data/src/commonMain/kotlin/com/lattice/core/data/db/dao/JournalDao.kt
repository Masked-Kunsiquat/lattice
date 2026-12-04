package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.lattice.core.data.db.entities.EntryEntity

@Dao
interface JournalDao {
    @Insert
    suspend fun insertEntry(entry: EntryEntity): Long

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun getEntry(id: Long): EntryEntity?
}

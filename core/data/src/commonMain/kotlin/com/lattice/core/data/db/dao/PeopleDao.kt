package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.lattice.core.data.db.entities.PersonEntity

@Dao
interface PeopleDao {
    @Insert
    suspend fun insertPerson(person: PersonEntity): Long

    @Query("SELECT * FROM people WHERE id = :id")
    suspend fun getPerson(id: Long): PersonEntity?
}

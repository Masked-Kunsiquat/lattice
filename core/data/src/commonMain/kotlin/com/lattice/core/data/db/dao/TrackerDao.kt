package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import com.lattice.core.data.db.entities.TrackerEntity

@Dao
interface TrackerDao {
    @Query("SELECT * FROM trackers ORDER BY board_order")
    suspend fun getAll(): List<TrackerEntity>
}

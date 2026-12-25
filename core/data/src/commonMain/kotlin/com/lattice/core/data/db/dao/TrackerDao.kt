package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.lattice.core.data.db.entities.TrackerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackerDao {
    @Query("SELECT * FROM trackers ORDER BY board_order")
    suspend fun getAll(): List<TrackerEntity>

    @Query("SELECT * FROM trackers ORDER BY board_order, id")
    fun observeAll(): Flow<List<TrackerEntity>>

    @Query("SELECT * FROM trackers WHERE on_board = 1 AND archived = 0 ORDER BY board_order, id")
    fun observeBoard(): Flow<List<TrackerEntity>>

    @Query("SELECT * FROM trackers WHERE tag IN (:tags)")
    suspend fun getByTags(tags: List<String>): List<TrackerEntity>

    @Query("SELECT MAX(board_order) FROM trackers")
    suspend fun maxBoardOrder(): Int?

    @Insert
    suspend fun insert(tracker: TrackerEntity): Long

    /** Returns the number of rows updated. */
    @Update
    suspend fun update(tracker: TrackerEntity): Int

    @Query("SELECT * FROM trackers WHERE tag = :tag")
    suspend fun getByTag(tag: String): TrackerEntity?

    @Query("UPDATE trackers SET board_order = :order WHERE id = :id")
    suspend fun setBoardOrder(id: Long, order: Int)

    @Query("UPDATE trackers SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean): Int
}

package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.lattice.core.data.db.entities.DetailCategoryEntity
import com.lattice.core.data.db.entities.GiftEntity
import com.lattice.core.data.db.entities.PersonDateEntity
import com.lattice.core.data.db.entities.PersonDetailEntity
import kotlinx.coroutines.flow.Flow

/** A detail joined with its source entry's local date. */
data class DetailRow(
    val id: Long,
    val personId: Long,
    val categoryId: Long,
    val text: String,
    val sourceEntryId: Long?,
    val sourceDate: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Dao
interface MemoryDao {
    @Query("SELECT * FROM detail_categories ORDER BY sort_order, id")
    fun categories(): Flow<List<DetailCategoryEntity>>

    @Query("SELECT * FROM detail_categories ORDER BY sort_order, id")
    suspend fun categoriesNow(): List<DetailCategoryEntity>

    @Query("SELECT COUNT(*) FROM people WHERE id = :id")
    suspend fun personExists(id: Long): Int

    @Query("SELECT * FROM detail_categories WHERE id = :id")
    suspend fun getCategory(id: Long): DetailCategoryEntity?

    @Insert
    suspend fun insertCategory(category: DetailCategoryEntity): Long

    @Update
    suspend fun updateCategory(category: DetailCategoryEntity)

    @Query("UPDATE detail_categories SET sort_order = :sortOrder WHERE id = :id")
    suspend fun setCategorySort(id: Long, sortOrder: Int)

    @Query("SELECT MAX(sort_order) FROM detail_categories")
    suspend fun maxCategorySort(): Int?

    /** Returns the rows deleted. Its details cascade. */
    @Query("DELETE FROM detail_categories WHERE id = :id")
    suspend fun deleteCategory(id: Long): Int

    @Query("SELECT COUNT(*) FROM person_details WHERE category_id = :categoryId")
    suspend fun detailCount(categoryId: Long): Int

    @Query(
        "SELECT d.id AS id, d.person_id AS personId, d.category_id AS categoryId, d.text AS text, " +
            "d.source_entry_id AS sourceEntryId, e.local_date AS sourceDate, " +
            "d.created_at AS createdAt, d.updated_at AS updatedAt " +
            "FROM person_details d LEFT JOIN entries e ON e.id = d.source_entry_id " +
            "WHERE d.person_id = :personId ORDER BY d.created_at DESC, d.id DESC",
    )
    fun details(personId: Long): Flow<List<DetailRow>>

    @Query("SELECT * FROM person_details WHERE id = :id")
    suspend fun getDetail(id: Long): PersonDetailEntity?

    @Insert
    suspend fun insertDetail(detail: PersonDetailEntity): Long

    @Update
    suspend fun updateDetail(detail: PersonDetailEntity)

    @Query("DELETE FROM person_details WHERE id = :id")
    suspend fun deleteDetail(id: Long): Int

    @Query("SELECT text FROM person_details WHERE person_id = :personId")
    suspend fun detailTexts(personId: Long): List<String>

    @Query("SELECT * FROM person_dates WHERE person_id = :personId")
    fun dates(personId: Long): Flow<List<PersonDateEntity>>

    @Query("SELECT * FROM person_dates WHERE id = :id")
    suspend fun getDate(id: Long): PersonDateEntity?

    @Insert
    suspend fun insertDate(date: PersonDateEntity): Long

    @Update
    suspend fun updateDate(date: PersonDateEntity)

    @Query("DELETE FROM person_dates WHERE id = :id")
    suspend fun deleteDate(id: Long): Int

    @Query("SELECT * FROM gifts WHERE person_id = :personId")
    fun gifts(personId: Long): Flow<List<GiftEntity>>

    @Query("SELECT * FROM gifts WHERE id = :id")
    suspend fun getGift(id: Long): GiftEntity?

    @Insert
    suspend fun insertGift(gift: GiftEntity): Long

    @Update
    suspend fun updateGift(gift: GiftEntity)

    @Query("DELETE FROM gifts WHERE id = :id")
    suspend fun deleteGift(id: Long): Int

    @Query("SELECT text FROM gifts WHERE person_id = :personId")
    suspend fun giftTexts(personId: Long): List<String>

    @Query(
        "SELECT text FROM gifts WHERE person_id = :personId AND status = 'given' " +
            "ORDER BY (given_on IS NULL), given_on DESC, id DESC LIMIT 3",
    )
    suspend fun recentGivenTexts(personId: Long): List<String>
}

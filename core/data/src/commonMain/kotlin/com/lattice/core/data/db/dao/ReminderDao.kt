package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.lattice.core.data.db.entities.SnoozeEntity
import com.lattice.core.data.db.entities.StayInTouchEntity
import kotlinx.coroutines.flow.Flow

/** A stay-in-touch row with the person's name, last "with" date and newest detail text. */
data class TouchRow(
    val personId: Long,
    val name: String,
    val everyWeeks: Int,
    val enabledAt: Long,
    val lastWith: String?,
    val opener: String?,
)

/** A person's date with the person's name. */
data class DateRow(
    val dateId: Long,
    val personId: Long,
    val name: String,
    val label: String,
    val month: Int,
    val day: Int,
    val year: Int?,
    val repeatsYearly: Boolean,
    val headsUpDays: Int?,
)

data class IdeaRow(val personId: Long, val text: String)

private const val LAST_WITH =
    "(SELECT MAX(e.local_date) FROM entry_contacts c JOIN entries e ON e.id = c.entry_id WHERE c.person_id = p.id)"
private const val OPENER =
    "(SELECT d.text FROM person_details d WHERE d.person_id = p.id ORDER BY d.created_at DESC, d.id DESC LIMIT 1)"

@Dao
interface ReminderDao {
    @Query(
        "SELECT s.person_id AS personId, p.display_name AS name, s.every_weeks AS everyWeeks, " +
            "s.enabled_at AS enabledAt, $LAST_WITH AS lastWith, $OPENER AS opener " +
            "FROM stay_in_touch s JOIN people p ON p.id = s.person_id WHERE p.archived = 0",
    )
    fun touchRows(): Flow<List<TouchRow>>

    @Query(
        "SELECT s.person_id AS personId, p.display_name AS name, s.every_weeks AS everyWeeks, " +
            "s.enabled_at AS enabledAt, $LAST_WITH AS lastWith, $OPENER AS opener " +
            "FROM stay_in_touch s JOIN people p ON p.id = s.person_id WHERE s.person_id = :personId",
    )
    fun touchRow(personId: Long): Flow<TouchRow?>

    @Query(
        "SELECT d.id AS dateId, d.person_id AS personId, p.display_name AS name, d.label AS label, " +
            "d.month AS month, d.day AS day, d.year AS year, d.repeats_yearly AS repeatsYearly, " +
            "d.heads_up_days AS headsUpDays FROM person_dates d JOIN people p ON p.id = d.person_id " +
            "WHERE p.archived = 0 AND d.heads_up_days IS NOT NULL",
    )
    fun dateRows(): Flow<List<DateRow>>

    @Query("SELECT person_id AS personId, text FROM gifts WHERE status = 'idea' ORDER BY created_at, id")
    fun ideas(): Flow<List<IdeaRow>>

    @Query("SELECT * FROM snoozes")
    fun snoozes(): Flow<List<SnoozeEntity>>

    @Query("SELECT * FROM snoozes")
    suspend fun snoozesNow(): List<SnoozeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnooze(snooze: SnoozeEntity)

    @Query("DELETE FROM snoozes WHERE item_key = :key")
    suspend fun deleteSnooze(key: String): Int

    @Query("SELECT COUNT(*) FROM person_dates WHERE id = :id")
    suspend fun dateExists(id: Long): Int

    @Query("SELECT COUNT(*) FROM stay_in_touch WHERE person_id = :personId")
    suspend fun touchExists(personId: Long): Int

    @Query("SELECT COUNT(*) FROM people WHERE id = :id")
    suspend fun personExists(id: Long): Int

    @Query("SELECT * FROM stay_in_touch WHERE person_id = :personId")
    suspend fun getStayInTouch(personId: Long): StayInTouchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStayInTouch(row: StayInTouchEntity)

    @Query("DELETE FROM stay_in_touch WHERE person_id = :personId")
    suspend fun deleteStayInTouch(personId: Long): Int
}

package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomRawQuery
import androidx.room.Transaction
import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.db.entities.EntryWithRelations

data class PersonName(val id: Long, val name: String)

/** Journal search (#39). The raw queries come from `buildSearchQuery` and `buildCountQuery` only. */
@Dao
interface SearchDao {
    @RawQuery
    suspend fun ids(query: RoomRawQuery): List<Long>

    @RawQuery
    suspend fun count(query: RoomRawQuery): Int

    /** The distinct place or context tokens in use, most used first, ties by name. */
    @Query("SELECT value FROM entry_contexts WHERE kind = :kind GROUP BY value ORDER BY count(*) DESC, value")
    suspend fun usedTokens(kind: ContextKind): List<String>

    /** Everyone's id and name, archived people included: a typed word may be part of a shown name (#143). */
    @Query("SELECT id, display_name AS name FROM people")
    suspend fun peopleNames(): List<PersonName>

    @Transaction
    @Query("SELECT * FROM entries WHERE id IN (:ids)")
    suspend fun items(ids: List<Long>): List<EntryWithRelations>
}

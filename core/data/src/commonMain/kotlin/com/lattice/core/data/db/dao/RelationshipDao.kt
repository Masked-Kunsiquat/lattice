package com.lattice.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.lattice.core.data.db.entities.PersonLabelEntity
import com.lattice.core.data.db.entities.PersonLinkEntity
import com.lattice.core.data.db.entities.RelationshipLabelEntity
import kotlinx.coroutines.flow.Flow

/**
 * One link as seen from a viewer: the other person, what they are to the viewer ([otherIs]) and
 * what the viewer is to them ([personIs]).
 */
data class LinkRow(
    val linkId: Long,
    val otherId: Long,
    val otherName: String,
    val otherIs: String,
    val personIs: String,
)

@Dao
interface RelationshipDao {
    @Query("SELECT * FROM relationship_labels ORDER BY sort_order, id")
    fun labels(): Flow<List<RelationshipLabelEntity>>

    @Query("SELECT * FROM relationship_labels ORDER BY sort_order, id")
    suspend fun labelsNow(): List<RelationshipLabelEntity>

    @Query("SELECT * FROM relationship_labels WHERE id = :id")
    suspend fun getLabel(id: Long): RelationshipLabelEntity?

    @Query("SELECT MAX(sort_order) FROM relationship_labels")
    suspend fun maxLabelSort(): Int?

    @Insert
    suspend fun insertLabel(label: RelationshipLabelEntity): Long

    @Update
    suspend fun updateLabel(label: RelationshipLabelEntity)

    /** Assignments cascade. */
    @Query("DELETE FROM relationship_labels WHERE id = :id")
    suspend fun deleteLabel(id: Long)

    /** The labels [personId] holds, in label order. */
    @Query(
        "SELECT r.* FROM relationship_labels r JOIN person_labels pl ON pl.label_id = r.id " +
            "WHERE pl.person_id = :personId ORDER BY r.sort_order, r.id",
    )
    fun personLabels(personId: Long): Flow<List<RelationshipLabelEntity>>

    @Query("DELETE FROM person_labels WHERE person_id = :personId")
    suspend fun clearPersonLabels(personId: Long)

    @Insert
    suspend fun insertPersonLabels(rows: List<PersonLabelEntity>)

    @Query("SELECT COUNT(*) FROM relationship_labels WHERE id IN (:ids)")
    suspend fun countLabels(ids: Collection<Long>): Int

    @Query("SELECT COUNT(*) FROM people WHERE id = :id")
    suspend fun personExists(id: Long): Int

    @Query(
        "SELECT l.id AS linkId, " +
            "CASE WHEN l.person_a = :personId THEN l.person_b ELSE l.person_a END AS otherId, " +
            "p.display_name AS otherName, " +
            "CASE WHEN l.person_a = :personId THEN l.label_a_to_b ELSE l.label_b_to_a END AS otherIs, " +
            "CASE WHEN l.person_a = :personId THEN l.label_b_to_a ELSE l.label_a_to_b END AS personIs " +
            "FROM person_links l JOIN people p " +
            "ON p.id = (CASE WHEN l.person_a = :personId THEN l.person_b ELSE l.person_a END) " +
            "WHERE l.person_a = :personId OR l.person_b = :personId " +
            "ORDER BY p.display_name COLLATE NOCASE, l.id",
    )
    fun links(personId: Long): Flow<List<LinkRow>>

    @Query("SELECT * FROM person_links WHERE person_a = :a AND person_b = :b")
    suspend fun findLink(a: Long, b: Long): PersonLinkEntity?

    @Query("SELECT * FROM person_links WHERE id = :id")
    suspend fun getLink(id: Long): PersonLinkEntity?

    @Insert
    suspend fun insertLink(link: PersonLinkEntity): Long

    @Update
    suspend fun updateLink(link: PersonLinkEntity)

    @Query("DELETE FROM person_links WHERE id = :id")
    suspend fun deleteLink(id: Long)
}

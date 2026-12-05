package com.lattice.core.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A tag for how someone is known: the built-in ones (keyed) and the user's own (no key). */
@Entity(
    tableName = "relationship_labels",
    indices = [Index(value = ["builtin_key"], unique = true)],
)
data class RelationshipLabelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "builtin_key") val builtinKey: String? = null,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "person_labels",
    primaryKeys = ["person_id", "label_id"],
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = RelationshipLabelEntity::class,
            parentColumns = ["id"],
            childColumns = ["label_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("label_id")],
)
data class PersonLabelEntity(
    @ColumnInfo(name = "person_id") val personId: Long,
    @ColumnInfo(name = "label_id") val labelId: Long,
)

/**
 * A link between two people, stored with `personA < personB`. [labelAToB] is what B is to A (shown
 * next to B's name on A's page); [labelBToA] is what A is to B.
 */
@Entity(
    tableName = "person_links",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_a"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_b"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["person_a", "person_b"], unique = true), Index("person_b")],
)
data class PersonLinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "person_a") val personA: Long,
    @ColumnInfo(name = "person_b") val personB: Long,
    @ColumnInfo(name = "label_a_to_b") val labelAToB: String,
    @ColumnInfo(name = "label_b_to_a") val labelBToA: String,
)

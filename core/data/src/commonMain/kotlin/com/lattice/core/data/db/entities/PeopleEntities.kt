package com.lattice.core.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lattice.core.data.db.ContactMode

@Entity(tableName = "people")
data class PersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val archived: Boolean = false,
)

/** Old handles stay as aliases after a rename. */
@Entity(
    tableName = "person_handles",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("person_id")],
)
data class PersonHandleEntity(
    /** Lowercase. */
    @PrimaryKey val handle: String,
    @ColumnInfo(name = "person_id") val personId: Long,
    @ColumnInfo(name = "is_primary") val isPrimary: Boolean,
)

/** The only contact: written solely by an explicit "with" tap in a check-in. */
@Entity(
    tableName = "entry_contacts",
    primaryKeys = ["entry_id", "person_id"],
    foreignKeys = [
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("person_id")],
)
data class EntryContactEntity(
    @ColumnInfo(name = "entry_id") val entryId: Long,
    @ColumnInfo(name = "person_id") val personId: Long,
    val mode: ContactMode? = null,
)

/** Derived from text and rebuilt on save. Never implies contact. */
@Entity(
    tableName = "entry_mentions",
    primaryKeys = ["entry_id", "person_id"],
    foreignKeys = [
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("person_id")],
)
data class EntryMentionEntity(
    @ColumnInfo(name = "entry_id") val entryId: Long,
    @ColumnInfo(name = "person_id") val personId: Long,
)

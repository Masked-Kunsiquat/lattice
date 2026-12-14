package com.lattice.core.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lattice.core.data.db.ContextKind
import com.lattice.core.data.db.EntryKind

@Entity(tableName = "entries", indices = [Index("local_date"), Index("occurred_at")])
data class EntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: EntryKind,
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    /** ISO `yyyy-MM-dd`. */
    @ColumnInfo(name = "local_date") val localDate: String,
    val valence: Double? = null,
    val energy: Double? = null,
    @ColumnInfo(defaultValue = "''") val text: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "entry_contexts",
    primaryKeys = ["entry_id", "kind", "value"],
    foreignKeys = [
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class EntryContextEntity(
    @ColumnInfo(name = "entry_id") val entryId: Long,
    val kind: ContextKind,
    /** Lowercase. */
    val value: String,
)

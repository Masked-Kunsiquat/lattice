package com.lattice.core.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.db.TrackerKind

@Entity(tableName = "trackers", indices = [Index(value = ["tag"], unique = true)])
data class TrackerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Lowercase. */
    val tag: String,
    val label: String,
    val emoji: String,
    val kind: TrackerKind,
    val unit: String? = null,
    @ColumnInfo(name = "on_board") val onBoard: Boolean,
    @ColumnInfo(name = "board_order") val boardOrder: Int,
    val archived: Boolean = false,
)

@Entity(
    tableName = "tracker_events",
    foreignKeys = [
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackerEntity::class,
            parentColumns = ["id"],
            childColumns = ["tracker_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("entry_id"), Index("tracker_id")],
)
data class TrackerEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "entry_id") val entryId: Long,
    @ColumnInfo(name = "tracker_id") val trackerId: Long,
    val value: Double? = null,
    val source: EventSource,
)

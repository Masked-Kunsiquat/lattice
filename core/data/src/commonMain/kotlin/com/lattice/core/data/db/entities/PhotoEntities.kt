package com.lattice.core.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** A photo attached to an entry: the app-private file [fileName], shown in [position] order. */
@Entity(
    tableName = "entry_photos",
    foreignKeys = [
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["entry_id"]),
        Index(value = ["file_name"], unique = true),
    ],
)
data class EntryPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "entry_id") val entryId: Long,
    @ColumnInfo(name = "file_name") val fileName: String,
    val position: Int,
    val width: Int,
    val height: Int,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

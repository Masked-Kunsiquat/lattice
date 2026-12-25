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

/**
 * One photo per person: the app-private file [fileName] (a square, with its thumbnail). The row
 * goes with the person (cascade); the file goes by the clean-up, once no row names it.
 */
@Entity(
    tableName = "person_photos",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["file_name"], unique = true)],
)
data class PersonPhotoEntity(
    @PrimaryKey @ColumnInfo(name = "person_id") val personId: Long,
    @ColumnInfo(name = "file_name") val fileName: String,
    val width: Int,
    val height: Int,
)

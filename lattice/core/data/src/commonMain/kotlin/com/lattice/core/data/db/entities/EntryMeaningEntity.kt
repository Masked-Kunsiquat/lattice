package com.lattice.core.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * What an entry means, as the numbers a language model gave for each of its parts (#73). Made from the entry's text, so it is
 * never in a backup: a row that is missing, or was made from another text or by another [model], is made again.
 */
@Entity(
    tableName = "entry_meanings",
    foreignKeys = [
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
class EntryMeaningEntity(
    @PrimaryKey @ColumnInfo(name = "entry_id") val entryId: Long,
    val model: String,
    /** Of the text that was read, people's names included: a renamed person's entries are read again. */
    @ColumnInfo(name = "text_hash") val textHash: Long,
    /** The parts' numbers, one part after the other; empty for a text with nothing to read. */
    val numbers: ByteArray,
)

package com.lattice.core.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.PrimaryKey

/**
 * The full-text index over `entries.text` for search (#39). External content: the text lives only
 * in `entries`, and Room's triggers keep this index in step with every insert, update and delete.
 * `unicode61` with `remove_diacritics=2` matches regardless of case and accents. Derived: never
 * exported, never written directly. The rowid is the entry id.
 */
@Fts4(
    contentEntity = EntryEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    tokenizerArgs = ["remove_diacritics=2"],
)
@Entity(tableName = "entries_fts")
data class EntryFtsEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Long,
    val text: String,
)

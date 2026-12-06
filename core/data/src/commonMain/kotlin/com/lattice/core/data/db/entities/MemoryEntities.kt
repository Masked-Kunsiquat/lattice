package com.lattice.core.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lattice.core.data.db.GiftStatus

/** A heading facts are filed under: the built-in ones (keyed) and the user's own (no key). */
@Entity(
    tableName = "detail_categories",
    indices = [Index(value = ["builtin_key"], unique = true)],
)
data class DetailCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "builtin_key") val builtinKey: String? = null,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    val hidden: Boolean = false,
)

/** One fact about a person. Deleting its source entry keeps the fact. */
@Entity(
    tableName = "person_details",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DetailCategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_entry_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("person_id"), Index("category_id"), Index("source_entry_id")],
)
data class PersonDetailEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "person_id") val personId: Long,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    val text: String,
    @ColumnInfo(name = "source_entry_id") val sourceEntryId: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** A birthday or other date. A null [headsUpDays] means no reminder. */
@Entity(
    tableName = "person_dates",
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
data class PersonDateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "person_id") val personId: Long,
    val label: String,
    val month: Int,
    val day: Int,
    val year: Int? = null,
    @ColumnInfo(name = "repeats_yearly") val repeatsYearly: Boolean,
    @ColumnInfo(name = "heads_up_days") val headsUpDays: Int? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** A gift idea, then bought, then given. Dates are ISO local dates. */
@Entity(
    tableName = "gifts",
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
data class GiftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "person_id") val personId: Long,
    val text: String,
    val occasion: String? = null,
    val status: GiftStatus,
    @ColumnInfo(name = "bought_on") val boughtOn: String? = null,
    @ColumnInfo(name = "given_on") val givenOn: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

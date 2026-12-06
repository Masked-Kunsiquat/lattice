package com.lattice.core.data.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/** Opt-in nudge to be with someone every [everyWeeks] weeks, counted from [enabledAt] at first. */
@Entity(
    tableName = "stay_in_touch",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["person_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class StayInTouchEntity(
    @PrimaryKey @ColumnInfo(name = "person_id") val personId: Long,
    @ColumnInfo(name = "every_weeks") val everyWeeks: Int,
    @ColumnInfo(name = "enabled_at") val enabledAt: Long,
)

/** A snoozed reminder item, hidden until the ISO local date [until]. */
@Entity(tableName = "snoozes")
data class SnoozeEntity(
    @PrimaryKey @ColumnInfo(name = "item_key") val itemKey: String,
    val until: String,
)

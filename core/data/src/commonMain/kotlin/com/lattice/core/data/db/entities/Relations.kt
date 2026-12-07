package com.lattice.core.data.db.entities

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation

/** A tracker event with its tracker (archived or not, so history always resolves its tag). */
data class TrackerEventWithTracker(
    @Embedded val event: TrackerEventEntity,
    @Relation(parentColumn = "tracker_id", entityColumn = "id")
    val tracker: TrackerEntity,
)

/** An entry with everything the timeline shows. Load it only through `@Transaction` queries. */
data class EntryWithRelations(
    @Embedded val entry: EntryEntity,
    @Relation(entity = TrackerEventEntity::class, parentColumn = "id", entityColumn = "entry_id")
    val events: List<TrackerEventWithTracker>,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(EntryContactEntity::class, parentColumn = "entry_id", entityColumn = "person_id"),
    )
    val withPeople: List<PersonEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(EntryMentionEntity::class, parentColumn = "entry_id", entityColumn = "person_id"),
    )
    val mentioned: List<PersonEntity>,
    @Relation(parentColumn = "id", entityColumn = "entry_id")
    val photos: List<EntryPhotoEntity>,
)

data class PersonWithHandles(
    @Embedded val person: PersonEntity,
    @Relation(parentColumn = "id", entityColumn = "person_id")
    val handles: List<PersonHandleEntity>,
)

/** A people-list row as SQL returns it; `lastWith` is an ISO date from `entry_contacts` only. */
data class PersonSummaryRow(
    val id: Long,
    val displayName: String,
    val handle: String,
    val lastWith: String?,
    val archived: Boolean,
)

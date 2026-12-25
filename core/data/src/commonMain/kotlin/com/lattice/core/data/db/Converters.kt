package com.lattice.core.data.db

import androidx.room.TypeConverter

/** Stores each enum as its lowercase name (`IN_PERSON` is stored as `in_person`). */
class Converters {
    @TypeConverter fun entryKindToDb(v: EntryKind): String = v.name.lowercase()

    @TypeConverter fun entryKindFromDb(v: String): EntryKind = EntryKind.valueOf(v.uppercase())

    @TypeConverter fun trackerKindToDb(v: TrackerKind): String = v.name.lowercase()

    @TypeConverter fun trackerKindFromDb(v: String): TrackerKind = TrackerKind.valueOf(v.uppercase())

    @TypeConverter fun eventSourceToDb(v: EventSource): String = v.name.lowercase()

    @TypeConverter fun eventSourceFromDb(v: String): EventSource = EventSource.valueOf(v.uppercase())

    @TypeConverter fun contactModeToDb(v: ContactMode?): String? = v?.name?.lowercase()

    @TypeConverter fun contactModeFromDb(v: String?): ContactMode? = v?.let { ContactMode.valueOf(it.uppercase()) }

    @TypeConverter fun contextKindToDb(v: ContextKind): String = v.name.lowercase()

    @TypeConverter fun contextKindFromDb(v: String): ContextKind = ContextKind.valueOf(v.uppercase())

    @TypeConverter fun giftStatusToDb(v: GiftStatus): String = v.name.lowercase()

    @TypeConverter fun giftStatusFromDb(v: String): GiftStatus = GiftStatus.valueOf(v.uppercase())
}

package com.lattice.core.data.db

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The serial names are the database values (see Converters), so the export file stores what the
// database stores.

/**
 * Left over from when a check-in and an entry were two kinds of thing (#180). Every save writes [ENTRY];
 * rows and backups from before may hold [CHECKIN]. Nothing should ask it: the column goes with the next
 * change that has to rebuild the `entries` table.
 */
@Serializable
enum class EntryKind {
    @SerialName("checkin")
    CHECKIN,

    @SerialName("entry")
    ENTRY,
}

@Serializable
enum class TrackerKind {
    @SerialName("toggle")
    TOGGLE,

    @SerialName("count")
    COUNT,

    @SerialName("value")
    VALUE,
}

@Serializable
enum class EventSource {
    @SerialName("tap")
    TAP,

    @SerialName("text")
    TEXT,
}

@Serializable
enum class ContactMode {
    @SerialName("in_person")
    IN_PERSON,

    @SerialName("call")
    CALL,

    @SerialName("messages")
    MESSAGES,
}

@Serializable
enum class ContextKind {
    @SerialName("context")
    CONTEXT,

    @SerialName("place")
    PLACE,
}

@Serializable
enum class GiftStatus {
    @SerialName("idea")
    IDEA,

    @SerialName("bought")
    BOUGHT,

    @SerialName("given")
    GIVEN,
}

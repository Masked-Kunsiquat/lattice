package com.lattice.core.data.model

import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.PersonHandleEntity
import com.lattice.core.data.mood.Mood
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

/**
 * A check-in as its form holds it: the mood, the taps, the explicit "with" people and an optional note.
 * [photos] null means none for a new check-in and keeps the current photos in an update; a list
 * (empty included) replaces them. [occurredAt] null is now for a new check-in and keeps the stored
 * time in an update.
 */
data class CheckInDraft(
    val mood: Mood,
    val taps: List<TrackerTap>,
    val with: List<WithPerson>,
    val note: String,
    val photos: List<PhotoRef>? = null,
    val occurredAt: Instant? = null,
)

/** One tap on a tracker; [value] is null for toggles. */
data class TrackerTap(val trackerId: Long, val value: Double?)

/** An explicit "with" tap: the only thing that writes contact. */
data class WithPerson(val personId: Long, val mode: ContactMode?)

/**
 * A long entry, or an edit of any entry's text (check-ins keep their mood, taps and contacts).
 * [photos] null keeps the entry's current photos untouched; a list (empty included) replaces them.
 */
data class EntryDraft(val text: String, val mood: Mood?, val occurredAt: Instant, val photos: List<PhotoRef>? = null)

/**
 * One tracker's events on a day, across every entry: how many there were, their [total] (an event
 * with no value counts 1, so a count tracker's taps and a toggle add up) and the [last] value given.
 */
data class TrackerDay(val events: Int, val total: Double, val last: Double?)

/** A tracker event as shown on an entry. */
data class TrackerUse(val trackerId: Long, val tag: String, val emoji: String, val value: Double?, val source: EventSource)

/** A photo on an entry: its file name in the photo store and its stored size. */
data class PhotoRef(val fileName: String, val width: Int, val height: Int)

data class PersonRef(val id: Long, val displayName: String)

/** One entry as the timeline shows it. [localDate] is the date stored at write time. */
data class TimelineItem(
    val id: Long,
    val kind: EntryKind,
    val occurredAt: Instant,
    val localDate: LocalDate,
    val mood: Mood?,
    val text: String,
    val trackers: List<TrackerUse>,
    val withPeople: List<PersonRef>,
    val mentioned: List<PersonRef>,
    val photos: List<PhotoRef> = emptyList(),
)

/**
 * A row of the people list. [handle] is the primary handle. [lastWith] comes only from
 * `entry_contacts`. Archived people are included with [archived] set.
 */
data class PersonSummary(
    val id: Long,
    val displayName: String,
    val handle: String,
    val lastWith: LocalDate?,
    val archived: Boolean = false,
)

/**
 * A person's page. [handles] lists the primary handle first, then the old aliases.
 * [withHistory] are entries with an explicit contact; [mentionedIn] are entries whose text
 * mentions them. Both are newest first.
 */
data class PersonPage(
    val person: PersonEntity,
    val handles: List<PersonHandleEntity>,
    val withHistory: List<TimelineItem>,
    val mentionedIn: List<TimelineItem>,
    val lastWith: LocalDate?,
)

package com.lattice.features.journal.form

import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.components.MomentUi
import com.lattice.core.ui.text.UiText
import com.lattice.features.journal.entry.PeoplePrompt
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

/**
 * How a form was opened: to edit [entryId], or for a new entry with what the way in already knows. The
 * timeline's faces give a [face], Today a [withPerson], and the composer's ↗ its [text] and face, with
 * [writing] true, which puts the text first.
 */
data class FormStart(
    val entryId: Long? = null,
    val face: Face? = null,
    val withPerson: Long? = null,
    val text: String? = null,
    val writing: Boolean = false,
)

/**
 * One tracker tile (the board's, then an edit's off-board ones) with its current tap state. [count] is meaningful for COUNT,
 * [value] for VALUE and [active] for TOGGLE (and is true for any kind that has a tap).
 */
data class BoardTracker(
    val id: Long,
    val emoji: String,
    val label: String,
    val kind: TrackerKind,
    val unit: String?,
    val active: Boolean,
    val count: Int,
    val value: Double?,
) {
    val tapped: Boolean get() = active || count > 0 || value != null
}

/**
 * A board tracker that earlier entries today already logged. [amount] is the day's total for a
 * count tracker, the last value for a value tracker, and null for a toggle.
 */
data class EarlierTracker(
    val id: Long,
    val emoji: String,
    val label: String,
    val kind: TrackerKind,
    val unit: String?,
    val amount: Double?,
)

/** A person who can be marked "with"; [mode] is only meaningful while [selected]. */
data class PersonChip(
    val id: Long,
    val name: String,
    val selected: Boolean,
    val mode: ContactMode?,
)

data class EntryFormUiState(
    /** An edit's entry is still being read: nothing can be shown or changed yet. */
    val loading: Boolean = false,
    /** The text comes first, with trackers and people behind one button; otherwise everything shows, mood first. */
    val writing: Boolean = false,
    val face: Face? = null,
    val energy: EnergyStep? = null,
    val board: List<BoardTracker> = emptyList(),
    /** What earlier entries today logged on the board's trackers, in board order. Display only. */
    val earlierToday: List<EarlierTracker> = emptyList(),
    /**
     * The 3 most recent non-archived people, plus anyone selected or picked beyond them, in repository order;
     * then, in an edit, the archived people the entry was with.
     */
    val people: List<PersonChip> = emptyList(),
    val text: String = "",
    /** Goes up when the view model replaces [text] itself (an entry was read): the field then takes it over. */
    val textGeneration: Int = 0,
    /** What the text may take, escaped, for the draft to survive a background kill. */
    val textBudget: Int = Int.MAX_VALUE,
    val photos: List<PhotoRef> = emptyList(),
    /** True while picked photos are being read and stored, or staged ones put back. */
    val addingPhotos: Boolean = false,
    /** The form takes changes: it is read, no save runs or is being checked, and it isn't done. */
    val editable: Boolean = true,
    val canSave: Boolean = false,
    /** True once everything is done (saved, and any new-people prompt answered). */
    val saved: Boolean = false,
    /** The entry's id once it is saved. */
    val savedId: Long? = null,
    /** A new entry's save moment (#125), shown once [saved]; null for an edit or a restored save. */
    val moment: MomentUi? = null,
    /** Handles in the saved text that belong to no one yet. */
    val peoplePrompt: PeoplePrompt = PeoplePrompt(),
    val error: UiText? = null,
    /** The form edits a saved entry. */
    val editing: Boolean = false,
    /** Any part of an entry is there (a face included): the page shows, and there is something to save. */
    val hasContent: Boolean = false,
    /** Leaving would lose something: an edit differs from what was read, or a new entry holds more than it was opened with. */
    val changed: Boolean = false,
    /** The entry's time; null while a new one follows the clock. */
    val occurredAt: Instant? = null,
    /** The entry is on today: its tiles say "today", and "that day" otherwise (#186). */
    val isToday: Boolean = true,
    /** The zone the time is shown and picked in. */
    val zone: TimeZone = TimeZone.UTC,
    /** Everyone, archived included, for `@` suggestions. */
    val everyone: List<PersonSummary> = emptyList(),
    /** Handle to shown name, for the "Shows as" preview. */
    val names: Map<String, String> = emptyMap(),
    /** The edited entry was deleted here: the screen leaves. */
    val deleted: Boolean = false,
    /** The edited entry no longer exists: the screen leaves. */
    val notFound: Boolean = false,
)

/** What the form's cards can ask for. */
interface EntryFormActions {
    fun setText(text: String)

    /** Picks [face]; the one already chosen is cleared, with its energy. */
    fun selectFace(face: Face)

    /** Null clears the energy. */
    fun selectEnergy(step: EnergyStep?)

    /** Toggle: flips on and off. Count: adds 1. Value: nothing (use [setTrackerValue]). */
    fun tapTracker(id: Long)

    /** Drops this tracker's tap (a tile's long press). */
    fun resetTracker(id: Long)

    /** Sets a value tracker's number; null removes the tap. */
    fun setTrackerValue(id: Long, value: Double?)

    fun toggleWith(personId: Long)
    fun setMode(personId: Long, mode: ContactMode?)

    /** Moves the entry to [at]. */
    fun setOccurredAt(at: Instant)

    fun removePhoto(fileName: String)

    /** "Write instead", on the page that only asks how you are. */
    fun writeInstead()

    fun save()

    /** Deletes the edited entry (the screen asked first). */
    fun delete()

    fun addPerson(handle: String, displayName: String)
    fun skipPerson(handle: String)
    fun dismissPending()
}

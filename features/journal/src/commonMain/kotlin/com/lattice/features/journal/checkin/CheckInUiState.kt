package com.lattice.features.journal.checkin

import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.ui.components.MomentUi
import com.lattice.core.ui.text.UiText

/**
 * One tracker on the board with its current tap state. [count] is meaningful for COUNT,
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
)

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

data class CheckInUiState(
    val face: Face? = null,
    val energy: EnergyStep? = null,
    val board: List<BoardTracker> = emptyList(),
    /** What earlier entries today logged on the board's trackers, in board order. Display only. */
    val earlierToday: List<EarlierTracker> = emptyList(),
    /** The 3 most recent non-archived people, plus anyone selected or picked beyond them, in repository order. */
    val people: List<PersonChip> = emptyList(),
    /** The person the check-in was opened with already marked "with" (from Today); that mark alone is not an extra. */
    val seededWith: Long? = null,
    val note: String = "",
    val photos: List<PhotoRef> = emptyList(),
    /** True while picked photos are being read and stored, or staged ones put back. */
    val addingPhotos: Boolean = false,
    /** Photos can be added or removed (no save is running). */
    val photosEditable: Boolean = true,
    val canSave: Boolean = false,
    val saved: Boolean = false,
    /** The save moment to show before the screen closes (#125); null after a restored save. */
    val moment: MomentUi? = null,
    /** Non-archived people available to the check-in's shared name/handle search. */
    val searchablePeople: List<PersonSummary> = emptyList(),
    /** A user-facing message when the last save failed; null otherwise. */
    val error: UiText? = null,
)

package com.lattice.features.journal.saving

import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_settle_failed
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The message while a restored form can't tell whether its last save went through. */
internal val SETTLE_ERROR: UiText = uiText(Res.string.message_settle_failed)

/**
 * What a save submitted, kept in the saved state from its start until the form closes, so a form
 * restored after a kill can find the entry that save wrote ([JournalRepository.findSaved]). It
 * holds the submission itself, not the draft: a draft over the cap is not kept, so the restored
 * draft can be older than what was saved.
 */
@Serializable
internal data class SaveMarker(
    /** When the first save of this form started (epoch ms): the entry was created at or after it. */
    val startedMs: Long,
    /** `hashCode()` of the submitted (trimmed) text; the text itself may be too long to keep. */
    val textHash: Int,
    val valence: Double?,
    /** Null for a check-in saved at "now". */
    val occurredAtMs: Long?,
) {
    val since: Instant get() = Instant.fromEpochMilliseconds(startedMs)
    val occurredAt: Instant? get() = occurredAtMs?.let { Instant.fromEpochMilliseconds(it) }

    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        /** Null for a missing or unreadable marker. */
        fun decode(saved: String?): SaveMarker? =
            saved?.let { runCatching { Json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

/** What a restored form learns about the save it was killed in. Its form is locked from [Checking] until [NotSaved] or [Saved]. */
internal sealed interface Settling {
    /** The database is being asked. */
    data object Checking : Settling

    /** It couldn't be asked: the form stays locked, and Save asks again ([SaveSettler.checkAgain]). */
    data object Failed : Settling

    /** That save never landed: the form is the owner's again. */
    data object NotSaved : Settling

    /** It landed as entry [id]; [textHash] is that of the text it saved, which a restored draft may not match. */
    data class Saved(val id: Long, val textHash: Int) : Settling
}

/**
 * Makes sure a save interrupted by a background kill never leads to a second copy of the entry. Every
 * form that saves a new entry has one: [started] keeps a [SaveMarker] under [key] while the save runs,
 * [failed] takes it back, and [restore] looks for what a killed form's save wrote.
 *
 * Rewriting an entry that was already there writes the same values again, so such an edit keeps no
 * marker and calls [forget] when it opens.
 */
internal class SaveSettler(
    private val journal: JournalRepository,
    private val savedState: SavedStateHandle,
    private val clock: AppClock,
    private val key: String,
    private val kind: EntryKind,
    private val scope: CoroutineScope,
    private val onSettling: (Settling) -> Unit,
) {
    /** A marker whose lookup failed, for [checkAgain]. */
    private var unsettled: SaveMarker? = null

    /** The marker as it was before the running save. */
    private var previous: String? = null

    /**
     * Looks up the save a restored form was killed in, if it kept a marker. The marker alone names it: the
     * draft may be gone (cleared by the save) or older. With no marker, nothing is reported.
     */
    fun restore() {
        val marker = SaveMarker.decode(savedState[key])
        if (marker == null) forget() else lookUp(marker)
    }

    /** Asks again after [Settling.Failed]; otherwise does nothing. */
    fun checkAgain() {
        unsettled?.let(::lookUp)
    }

    private fun lookUp(marker: SaveMarker) {
        unsettled = null
        onSettling(Settling.Checking)
        scope.launch {
            val found = journal.findSaved(marker.since, kind, marker.textHash, marker.valence, marker.occurredAt)
            if (found !is DataResult.Success) {
                unsettled = marker
                onSettling(Settling.Failed)
                return@launch
            }
            val id = found.data
            if (id == null) {
                forget()
                onSettling(Settling.NotSaved)
            } else {
                // The marker stays until the form closes: another kill before that must find the entry too.
                onSettling(Settling.Saved(id, marker.textHash))
            }
        }
    }

    /**
     * A save of [text] (as submitted, trimmed) starts. A later save of the same form keeps the first one's
     * start time, since the entry was created then. Returns true if this is the form's first save.
     */
    fun started(text: String, valence: Double?, occurredAt: Instant?): Boolean {
        val before: String? = savedState[key]
        previous = before
        val startedMs = SaveMarker.decode(before)?.startedMs ?: clock.now().toEpochMilliseconds()
        savedState[key] = SaveMarker(startedMs, text.hashCode(), valence, occurredAt?.toEpochMilliseconds()).encode()
        return before == null
    }

    /** The save that [started] failed: the marker is again what it was before it. */
    fun failed() {
        val before = previous
        if (before == null) forget() else savedState[key] = before
    }

    /** Drops the marker: the form is done with that save, or never needs one. */
    fun forget() {
        savedState.remove<String>(key)
    }
}

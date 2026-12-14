package com.lattice.features.journal.entry

import com.lattice.core.data.mood.Mood
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Instant

/**
 * The longest draft, as its encoded JSON, kept in the saved state. Measured on the encoded form
 * because escaping can double the text (each newline or quote becomes two characters). The saved
 * state travels in a Bundle, and a Bundle over the binder limit crashes the app when Android saves
 * it; a longer draft is not saved (Back still asks before discarding it).
 */
const val DRAFT_TEXT_CAP = 100_000

/** The `SavedStateHandle` key of the entry editor's unsaved form. */
internal const val EDITOR_DRAFT_KEY = "editor_draft"

/** When a save started (epoch ms), while it runs. */
internal const val EDITOR_SAVING_KEY = "editor_saving"

/** The entry editor's editable fields, as kept in the saved state across a background kill. */
@Serializable
internal data class EditorDraft(
    val text: String,
    /** Null when the draft has no mood. */
    val valence: Double?,
    val energy: Double?,
    val occurredAtMs: Long,
) {
    val mood: Mood? get() = valence?.let { Mood(it, energy) }
    val occurredAt: Instant get() = Instant.fromEpochMilliseconds(occurredAtMs)

    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun of(text: String, mood: Mood?, occurredAt: Instant) =
            EditorDraft(text, mood?.valence, mood?.energy, occurredAt.toEpochMilliseconds())

        /** Null for a missing or unreadable draft. */
        fun decode(saved: String?): EditorDraft? =
            saved?.let { runCatching { Json.decodeFromString(serializer(), it).also { d -> d.mood } }.getOrNull() }
    }
}

package com.lattice.features.journal.timeline.composer

import com.lattice.core.data.mood.Face
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The `SavedStateHandle` key of the composer's unsent text and face. */
const val COMPOSER_DRAFT_KEY = "composer_draft"

/** The composer's save marker (a `saving/SaveMarker`), from a send's start until the box clears or the save fails. */
const val COMPOSER_SAVING_KEY = "composer_saving"

/** The composer's box as kept in the saved state across a background kill. The face is its enum name. */
@Serializable
data class ComposerDraft(val text: String, val face: String?) {
    /** Null when the name is no longer a face (an old draft). */
    val faceOrNull: Face? get() = face?.let { n -> Face.entries.firstOrNull { it.name == n } }

    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun of(text: String, face: Face?) = ComposerDraft(text, face?.name)

        /** Null for a missing or unreadable draft. */
        fun decode(saved: String?): ComposerDraft? =
            saved?.let { runCatching { Json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

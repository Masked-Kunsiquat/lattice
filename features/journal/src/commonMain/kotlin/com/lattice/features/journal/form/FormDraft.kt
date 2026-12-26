package com.lattice.features.journal.form

import androidx.lifecycle.SavedStateHandle
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The `SavedStateHandle` key of the form's unsaved content ([FormDraft]). */
internal const val FORM_DRAFT_KEY = "form_draft"

/** The form's save marker (`saving/SaveMarker`), from a save's start until the form closes or the save fails. */
internal const val FORM_SAVING_KEY = "form_saving"

/** Set once a new form has taken what it was opened with: after a kill the route still holds it, but the owner may have cleared it. */
internal const val FORM_SEEDED_KEY = "form_seeded"

/** When a form opened for writing was opened (epoch ms): the entry's time until it is moved. */
internal const val FORM_OPENED_KEY = "form_opened"

/** What the owner entered, as kept in the saved state across a background kill. Enums by name. */
@Serializable
internal data class FormDraft(
    val face: String? = null,
    val energy: String? = null,
    val taps: List<DraftTap> = emptyList(),
    val with: List<DraftPerson> = emptyList(),
    /** People picked in the people picker, who stay on the chips when unmarked. */
    val picked: List<Long> = emptyList(),
    val text: String = "",
    /** The chosen time (epoch ms); absent until the chips are moved. */
    val occurredAtMs: Long? = null,
) {
    fun encode(): String = Json.encodeToString(serializer(), this)

    /** The encoded draft's length without its text's own (escaped) characters. */
    val overhead: Int get() = copy(text = "x").encode().length - 1

    companion object {
        /** The kept draft, null for a missing or unreadable one. */
        fun read(savedState: SavedStateHandle): FormDraft? =
            savedState.get<String>(FORM_DRAFT_KEY)?.let { runCatching { Json.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

@Serializable internal data class DraftTap(val trackerId: Long, val value: Double?)

@Serializable internal data class DraftPerson(val personId: Long, val mode: String?)

/** What this text may take, escaped, for the draft around it to fit in [cap]. */
internal fun FormDraft.textBudget(cap: Int): Int = cap - overhead

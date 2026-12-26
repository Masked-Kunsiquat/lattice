package com.lattice.features.journal.entry

import com.lattice.core.data.mood.Mood
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The longest draft, as its encoded JSON, kept in the saved state. Measured on the encoded form
 * because escaping can double the text (each newline or quote becomes two characters). The saved
 * state travels in a Bundle, and a Bundle over the binder limit crashes the app when Android saves
 * it; a longer draft is not saved (Back still asks before discarding it).
 */
const val DRAFT_TEXT_CAP = 100_000

/** The `SavedStateHandle` key of the entry editor's unsaved form. */
internal const val EDITOR_DRAFT_KEY = "editor_draft"

/**
 * Set once a new entry has taken the text and face handed to it (the timeline composer's ↗). The route still
 * carries them after a process death; without this, clearing the seeded text would bring it back.
 */
internal const val EDITOR_SEEDED_KEY = "editor_seeded"

/** The entry editor's save marker (`saving/SaveMarker`), from a save's start until the editor closes or the save fails. */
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

internal fun editorDraftEncodedLength(text: CharSequence, mood: Mood?, occurredAt: Instant): Int =
    EditorDraft.of(text.toString(), mood, occurredAt).encode().length

/**
 * The longest prefix whose saved editor form fits in [DRAFT_TEXT_CAP]. Measure the encoded JSON,
 * since quotes, newlines and control characters can expand to several characters when escaped.
 */
internal fun editorInsertedTextCut(
    before: CharSequence,
    inserted: CharSequence,
    after: CharSequence,
    mood: Mood?,
    occurredAt: Instant,
    maxEncodedLength: Int,
): Int {
    fun encodedLength(insertedPrefix: CharSequence) =
        EditorDraft.of(before.toString() + insertedPrefix + after, mood, occurredAt).encode().length

    if (encodedLength(inserted) <= maxEncodedLength) return inserted.length

    // The encoded length grows with the inserted prefix, so find the longest one that fits.
    var lo = 0
    var hi = inserted.length
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (encodedLength(inserted.subSequence(0, mid)) <= maxEncodedLength) lo = mid else hi = mid - 1
    }
    var cut = lo
    if (cut > 0 && cut < inserted.length && inserted[cut - 1].isHighSurrogate()) cut--
    return cut
}

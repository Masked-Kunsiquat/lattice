package com.lattice.features.journal.timeline.composer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.components.PersonSuggestionRows
import com.lattice.core.ui.components.atPickText
import com.lattice.core.ui.components.atWord
import com.lattice.core.ui.components.peopleMatching
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.entry.DRAFT_TEXT_CAP
import com.lattice.features.journal.entry.EditorDraft
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.composer_open
import com.lattice.features.journal.resources.composer_placeholder
import com.lattice.features.journal.resources.composer_send
import kotlin.time.Instant
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.stringResource

/**
 * The timeline's composer (#129): five faces, a box, and two buttons (open the full editor, save). The
 * box is [textState]; [state] decides what is enabled. A face tap with a blank box is [onFace]'s to
 * handle (it opens the check-in). While [ComposerUiState.locked] everything is off, so nothing can change
 * under a save.
 */
@Composable
internal fun Composer(
    state: ComposerUiState,
    textState: TextFieldState,
    onFace: (Face) -> Unit,
    onSend: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.screen, vertical = Spacing.item),
            verticalArrangement = Arrangement.spacedBy(Spacing.tight),
        ) {
            val at = atWord(textState)
            val suggestions = if (state.locked) emptyList() else at?.let { peopleMatching(state.people, it.prefix, limit = MAX_SUGGESTIONS) }.orEmpty()
            if (suggestions.isNotEmpty()) {
                PersonSuggestionRows(suggestions, onPick = { person ->
                    // Bounds from now, not from the last composition: a keystroke may have come in between.
                    val word = atWord(textState) ?: return@PersonSuggestionRows
                    val text = textState.text
                    val insert = atPickText(text, word, person.handle)
                    // edit {} skips the input transformation, so the budget is checked here: no room, no insert.
                    val proposed = StringBuilder(text.length + insert.length).append(text, 0, word.start).append(insert).append(text, word.end, text.length)
                    if (composerTextCut(proposed) == proposed.length) {
                        textState.edit {
                            replace(word.start, word.end, insert)
                            selection = TextRange(word.start + insert.length)
                        }
                    }
                })
            }
            MoodFaces(selected = state.face, onSelect = onFace, colored = true, enabled = !state.locked)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                OutlinedTextField(
                    state = textState,
                    // Read-only, not disabled: a disabled field drops focus and closes the keyboard after every save.
                    readOnly = state.locked,
                    inputTransformation = CutToComposerCap,
                    placeholder = { Text(stringResource(Res.string.composer_placeholder)) },
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onOpen, enabled = !state.locked) {
                    Icon(LatticeIcons.OpenInFull, contentDescription = stringResource(Res.string.composer_open))
                }
                IconButton(onClick = onSend, enabled = state.canSend) {
                    Icon(LatticeIcons.Send, contentDescription = stringResource(Res.string.composer_send))
                }
            }
            state.error?.let { Text(it.text(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/**
 * The composer's text field state: starts from [ComposerUiState.text], sends each edit to [onText], and
 * is reset to the state's text whenever [ComposerUiState.generation] goes up (the view model replaced
 * the text: a clear after a save, a hand-off, a restore).
 */
@Composable
internal fun rememberComposerText(state: ComposerUiState, onText: (String) -> Unit): TextFieldState {
    // Not rememberTextFieldState: that saves its text in the Bundle, and a huge text would crash saving state.
    // The view model's draft restores the text.
    val textState = remember { TextFieldState(state.text) }
    val latestText by rememberUpdatedState(state.text)
    val latestOnText by rememberUpdatedState(onText)
    LaunchedEffect(state.generation) {
        if (textState.text.toString() != latestText) textState.setTextAndPlaceCursorAtEnd(latestText)
    }
    LaunchedEffect(textState) {
        snapshotFlow { textState.text.toString() }.drop(1).collect { latestOnText(it) }
    }
    return textState
}

/** The composer sits above the keyboard with little room, so it offers fewer people than search. */
private const val MAX_SUGGESTIONS = 3

/** The face whose name makes the encoded draft longest: the budget is measured with it, so any face fits. */
private val LONGEST_FACE: Face = Face.entries.maxBy { ComposerDraft.of("", it).encode().length }

/**
 * How much longer the editor's saved draft is than the composer's for the same text (its time and energy
 * fields; the text is escaped the same in both). ↗ hands the text to the editor, which keeps its form the
 * same way, so what the composer keeps must fit there too, or a kill in the editor loses it.
 */
private val HANDOFF_EXTRA: Int = maxOf(
    0,
    Face.entries.maxOf { EditorDraft.of("", Mood(it.valence, null), Instant.fromEpochMilliseconds(Long.MAX_VALUE)).encode().length } -
        ComposerDraft.of("", LONGEST_FACE).encode().length,
)

/** The longer of the composer's saved draft and the editor's after a hand-off, for [text]. */
private fun encodedLength(text: CharSequence): Int = ComposerDraft.of(text.toString(), LONGEST_FACE).encode().length + HANDOFF_EXTRA

/** The worst JSON escape for one character (`\uXXXX`). */
private const val WORST_ESCAPE = 6

/**
 * Where the box's text is cut so its saved draft, as encoded JSON, stays within [DRAFT_TEXT_CAP] (the view
 * model stops saving a draft past it): never inside a surrogate pair. JSON escapes and the draft's other
 * fields count, so this is measured on the encoded form, not on characters.
 */
internal fun composerTextCut(s: CharSequence): Int {
    // Even if every character took the worst escape it would fit: no need to encode on each keystroke.
    if (s.length.toLong() * WORST_ESCAPE + encodedLength("") <= DRAFT_TEXT_CAP) return s.length
    // A long text that still fits costs one encode per keystroke; only one over the budget is searched.
    if (encodedLength(s) <= DRAFT_TEXT_CAP) return s.length
    // The encoded length only grows with the prefix, so the longest prefix that fits is found by halving.
    var lo = 0
    var hi = minOf(s.length, DRAFT_TEXT_CAP)
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (encodedLength(s.subSequence(0, mid)) <= DRAFT_TEXT_CAP) lo = mid else hi = mid - 1
    }
    var cut = lo
    if (cut > 0 && cut < s.length && s[cut - 1].isHighSurrogate()) cut--
    return cut
}

/** Text past the budget is cut, so a huge paste keeps its start and the draft can always be kept. */
internal val CutToComposerCap = InputTransformation {
    val cut = composerTextCut(asCharSequence())
    if (cut < length) replace(cut, length, "")
}

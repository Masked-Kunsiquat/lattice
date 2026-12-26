package com.lattice.features.journal.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import com.lattice.core.data.tokens.renderTokens
import com.lattice.core.ui.components.PersonSuggestionRows
import com.lattice.core.ui.components.atPickText
import com.lattice.core.ui.components.atWord
import com.lattice.core.ui.components.peopleMatching
import com.lattice.core.ui.text.tokenText
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.entry.rememberTokenHighlighting
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.composer_placeholder
import com.lattice.features.journal.resources.editor_shows_as
import com.lattice.features.journal.resources.editor_token_hint
import com.lattice.features.journal.saving.escapedLength
import com.lattice.features.journal.saving.insertedTextCut
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.stringResource

/**
 * The form's text field state: starts from [EntryFormUiState.text], sends each edit to [onText], and is reset
 * to the state's text whenever [EntryFormUiState.textGeneration] goes up (an entry was read). It is held
 * outside the field, which leaves the composition when the page scrolls it away.
 */
@Composable
internal fun rememberEntryText(state: EntryFormUiState, onText: (String) -> Unit): TextFieldState {
    // Not rememberTextFieldState: that saves its text in the Bundle, uncapped. The view model's draft restores it.
    val field = remember { TextFieldState(state.text) }
    val latestText by rememberUpdatedState(state.text)
    val latestOnText by rememberUpdatedState(onText)
    LaunchedEffect(state.textGeneration) {
        if (field.text.toString() != latestText) field.setTextAndPlaceCursorAtEnd(latestText)
    }
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.drop(1).collect { latestOnText(it) }
    }
    return field
}

/** The entry's text with its help: people for the `@` word being typed, and how the text will be shown once it has tokens. */
@Composable
internal fun EntryTextField(state: EntryFormUiState, field: TextFieldState, minLines: Int) {
    val cap = remember(state.textBudget) { textCap(state.textBudget) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.item)) {
        OutlinedTextField(
            state = field,
            inputTransformation = cap,
            placeholder = { Text(stringResource(Res.string.composer_placeholder)) },
            supportingText = { Text(stringResource(Res.string.editor_token_hint)) },
            outputTransformation = rememberTokenHighlighting(),
            // The view model ignores edits while a save runs or is being checked.
            readOnly = !state.editable,
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = minLines, maxHeightInLines = 12),
            modifier = Modifier.fillMaxWidth().testTag("entry-text"),
        )

        val at = if (state.editable) atWord(field) else null
        // Someone whose handle is already written in full has nothing left to complete.
        val suggestions = at?.let { word -> peopleMatching(state.everyone, word.prefix).filter { it.handle != word.prefix } }.orEmpty()
        if (suggestions.isNotEmpty()) {
            PersonSuggestionRows(suggestions, onPick = { person ->
                // Bounds from now, not from the last composition: a keystroke may have come in between.
                val word = atWord(field) ?: return@PersonSuggestionRows
                val text = field.text
                val insert = atPickText(text, word, person.handle)
                // edit {} skips the input transformation, so the budget is checked here: no room, no insert.
                val proposed = StringBuilder(text.length + insert.length).append(text, 0, word.start).append(insert).append(text, word.end, text.length)
                if (escapedLength(proposed) <= maxOf(state.textBudget, escapedLength(text))) {
                    field.edit {
                        replace(word.start, word.end, insert)
                        selection = TextRange(word.start + insert.length)
                    }
                }
            })
        }

        val shown = remember(state.text, state.names) { renderTokens(state.text, state.names) }
        if (shown.tokens.isNotEmpty()) {
            Text(
                buildAnnotatedString {
                    append(stringResource(Res.string.editor_shows_as))
                    append(' ')
                    append(tokenText(shown))
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("shows-as"),
            )
        }
    }
}

/** Keeps the text within what the saved draft can hold ([budget], escaped), so a kill never loses it; a longer entry only can't grow. */
private fun textCap(budget: Int) = InputTransformation {
    val allowed = maxOf(budget, escapedLength(originalText))
    if (changes.changeCount == 1) {
        val old = changes.getOriginalRange(0)
        val new = changes.getRange(0)
        val inserted = asCharSequence().subSequence(new.min, new.max)
        val cut = insertedTextCut(originalText.subSequence(0, old.min), inserted, originalText.subSequence(old.max, originalText.length), allowed)
        if (cut < inserted.length) replace(new.min, new.max, inserted.subSequence(0, cut))
    } else if (escapedLength(asCharSequence()) > allowed) {
        // The original text stays if a keyboard reports an over-budget edit as several changes.
        revertAllChanges()
    }
}

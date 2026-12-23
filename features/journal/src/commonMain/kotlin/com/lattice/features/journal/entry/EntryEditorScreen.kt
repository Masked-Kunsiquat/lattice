package com.lattice.features.journal.entry

import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.lattice.core.ui.platform.NotificationAccess
import com.lattice.core.ui.text.text
import com.lattice.features.journal.moment.MomentOverlay
import kotlinx.coroutines.flow.drop
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import com.lattice.core.data.tokens.renderTokens
import com.lattice.core.ui.components.FormHeader
import com.lattice.core.ui.components.PersonSuggestionRows
import com.lattice.core.ui.components.PinnedSaveBar
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.atWord
import com.lattice.core.ui.components.peopleMatching
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.tokenText
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.checkin_close
import com.lattice.features.journal.resources.composer_placeholder
import com.lattice.features.journal.resources.editor_shows_as
import com.lattice.features.journal.resources.more_options
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.features.journal.photos.LocalPhotoPicker
import com.lattice.features.journal.photos.ReceivePickedPhotos
import com.lattice.features.journal.photos.PhotoRow
import com.lattice.features.journal.checkin.formatValue
import com.lattice.features.journal.checkin.label
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Instant
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.cancel
import com.lattice.features.journal.resources.cant_be_undone
import com.lattice.features.journal.resources.clear
import com.lattice.features.journal.resources.delete
import com.lattice.features.journal.resources.delete_entry_title
import com.lattice.features.journal.resources.discard
import com.lattice.features.journal.resources.discard_text
import com.lattice.features.journal.resources.discard_title
import com.lattice.features.journal.resources.editor_edit_check_in
import com.lattice.features.journal.resources.editor_edit_entry
import com.lattice.features.journal.resources.editor_mood_optional
import com.lattice.features.journal.resources.editor_new_entry
import com.lattice.features.journal.resources.editor_token_hint
import com.lattice.features.journal.resources.editor_tracked
import com.lattice.features.journal.resources.editor_with
import com.lattice.features.journal.resources.keep_editing
import com.lattice.features.journal.resources.note
import com.lattice.features.journal.resources.save
import com.lattice.features.journal.resources.timeline_write
import org.jetbrains.compose.resources.stringResource

/**
 * Writes a new entry ([id] null) or edits one. [onSaved] runs after a save with the entry's id and
 * whether it was new (a new one after its save moment, #125, whose reminder offer asks for
 * [notifications] access); [onDeleted] runs after a delete, [onDone] when the editor closes (and when the entry is
 * gone). With unsaved changes, back and Close first ask "Discard changes?" (the content owns that).
 */
@Composable
fun EntryEditorScreen(
    id: Long?,
    onSaved: (id: Long, wasNew: Boolean) -> Unit,
    onDone: () -> Unit,
    onDeleted: () -> Unit = onDone,
    modifier: Modifier = Modifier,
    notifications: NotificationAccess? = null,
    startText: String? = null,
    startFace: Face? = null,
    viewModel: EntryEditorViewModel = koinViewModel(),
) {
    LaunchedEffect(id) { viewModel.load(id, startText, startFace) }
    // The screen may come back after midnight: the header's date is read again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshToday() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val picker = LocalPhotoPicker.current
    // Picked photos come back here, even after the activity was recreated with the picker open.
    ReceivePickedPhotos(picker, viewModel::addPhotos)
    LaunchedEffect(state.saved, state.deleted, state.notFound, state.moment) {
        val savedId = state.savedId
        when {
            state.deleted -> onDeleted()
            state.notFound -> onDone()
            // A new entry plays its save moment first (#125), which then closes the editor.
            state.saved && savedId != null && state.moment == null -> onSaved(savedId, state.isNew)
        }
    }
    EntryEditorContent(
        state = state,
        onClose = onDone,
        onText = viewModel::setText,
        onMood = viewModel::setMood,
        onClearMood = viewModel::clearMood,
        onOccurredAt = viewModel::setOccurredAt,
        onAddPhotos = picker?.let { p -> { p.pick() } },
        onRemovePhoto = viewModel::removePhoto,
        onSave = viewModel::save,
        onDelete = viewModel::delete,
        onAddPerson = viewModel::addPerson,
        onSkipPerson = viewModel::skipPerson,
        onDismissPending = viewModel::dismissPending,
        // Under the moment, the editor is out of TalkBack's reach.
        modifier = if (state.saved && state.moment != null) modifier.clearAndSetSemantics { } else modifier,
    )
    val moment = state.moment
    val savedId = state.savedId
    if (state.saved && moment != null && savedId != null) {
        MomentOverlay(
            moment,
            viewModel.today(),
            notifications,
            onClose = { onSaved(savedId, state.isNew) },
            onRemindMe = viewModel::remindMe,
            onNotNow = viewModel::notNow,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun EntryEditorContent(
    state: EntryEditorUiState,
    onClose: () -> Unit,
    onText: (String) -> Unit,
    onMood: (Mood) -> Unit,
    onClearMood: () -> Unit,
    onOccurredAt: (Instant) -> Unit,
    onAddPhotos: (() -> Unit)?,
    onRemovePhoto: (String) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onAddPerson: (String, String) -> Unit,
    onSkipPerson: (String) -> Unit,
    onDismissPending: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    // Back (system or Close) with unsaved changes asks first; a clean or saved editor just leaves.
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val guardBack = state.isDirty && !state.deleted && !state.saved
    val requestClose = { if (guardBack) confirmDiscard = true else onClose() }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = guardBack,
        onBackCompleted = { confirmDiscard = true },
    )
    // A date or time picked while the save runs, or once it is saved, would be dropped: the
    // buttons wait, and a picker left open closes.
    val timeLocked = state.saving || state.settling || state.saved
    LaunchedEffect(timeLocked) {
        if (timeLocked) {
            pickingDate = false
            pickingTime = false
        }
    }
    val highlighting = rememberTokenHighlighting()
    // The draft in SavedStateHandle restores the text. Do not save another, uncapped copy in the Bundle.
    val field = remember { TextFieldState(state.text) }
    val textCap = remember(state.mood, state.occurredAt) { editorTextCap(state.mood, state.occurredAt) }
    // The text the field last handed to the view model: when it comes back as state.text it is an
    // echo, and the field (maybe already a keystroke ahead) is left alone.
    val sent = remember { SentText() }
    // A change from the view model itself (an entry or a kept draft loading) replaces the field's text.
    LaunchedEffect(state.text) {
        if (state.text != sent.value && field.text.toString() != state.text) field.setTextAndPlaceCursorAtEnd(state.text)
    }
    val latestOnText by rememberUpdatedState(onText)
    // Only edits go to the view model: never the first frame, which may predate the loaded text.
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.drop(1).collect { sent.value = it; latestOnText(it) }
    }
    val local = state.occurredAt.toLocalDateTime(state.zone)

    if (state.isCheckIn) {
        CheckInModeEditor(
            state = state, field = field, textCap = textCap, highlighting = highlighting, local = local,
            timeLocked = timeLocked, onBack = requestClose, onPickDate = { pickingDate = true },
            onPickTime = { pickingTime = true }, onDelete = { confirmDelete = true }, onMood = onMood,
            onAddPhotos = onAddPhotos, onRemovePhoto = onRemovePhoto,
            onSave = { focus.clearFocus(); keyboard?.hide(); onSave() },
            modifier = modifier,
        )
    } else {
        LongEntryEditor(
            state = state, field = field, textCap = textCap, highlighting = highlighting, local = local,
            timeLocked = timeLocked, onBack = requestClose, onPickDate = { pickingDate = true },
            onPickTime = { pickingTime = true }, onDelete = { confirmDelete = true }, onMood = onMood,
            onClearMood = onClearMood, onAddPhotos = onAddPhotos, onRemovePhoto = onRemovePhoto,
            onSave = { focus.clearFocus(); keyboard?.hide(); onSave() },
            modifier = modifier,
        )
    }

    // A prompt opened while a save ran has nothing left to discard once the save lands (or the entry is gone).
    if (confirmDiscard && !state.saved && !state.deleted) {
        ConfirmDialog(
            title = stringResource(Res.string.discard_title),
            text = stringResource(Res.string.discard_text),
            confirmText = stringResource(Res.string.discard),
            onConfirm = { confirmDiscard = false; onClose() },
            onDismiss = { confirmDiscard = false },
            dismissText = stringResource(Res.string.keep_editing),
        )
    }

    if (pickingDate && !timeLocked) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = local.date.atUtcMidnightMillis())
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val date = Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.UTC).date
                        onOccurredAt(LocalDateTime(date, local.time).toInstant(state.zone))
                    }
                    pickingDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text(stringResource(Res.string.cancel)) } },
        ) { DatePicker(state = pickerState, modifier = Modifier.testTag("entry-date-picker")) }
    }

    if (pickingTime && !timeLocked) {
        val pickerState = rememberTimePickerState(initialHour = local.time.hour, initialMinute = local.time.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            confirmButton = {
                TextButton(onClick = {
                    onOccurredAt(LocalDateTime(local.date, LocalTime(pickerState.hour, pickerState.minute)).toInstant(state.zone))
                    pickingTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text(stringResource(Res.string.cancel)) } },
            text = { TimePicker(state = pickerState) },
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(Res.string.delete_entry_title),
            text = stringResource(Res.string.cant_be_undone),
            confirmText = stringResource(Res.string.delete),
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }

    if (state.peoplePrompt.pending.isNotEmpty()) {
        UnknownHandlesSheet(
            handles = state.peoplePrompt.pending.toList(),
            adding = state.peoplePrompt.adding,
            errors = state.peoplePrompt.errors,
            onAdd = onAddPerson,
            onSkip = onSkipPerson,
            onDismiss = onDismissPending,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CheckInModeEditor(
    state: EntryEditorUiState,
    field: TextFieldState,
    textCap: InputTransformation,
    highlighting: OutputTransformation,
    local: LocalDateTime,
    timeLocked: Boolean,
    onBack: () -> Unit,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
    onDelete: () -> Unit,
    onMood: (Mood) -> Unit,
    onAddPhotos: (() -> Unit)?,
    onRemovePhoto: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.editor_edit_check_in),
        onBack = onBack,
        actions = {
            if (!state.isNew) TextButton(onClick = onDelete) { Text(stringResource(Res.string.delete)) }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onPickDate, enabled = !timeLocked, modifier = Modifier.testTag("entry-date")) { Text(formatDate(local.date)) }
                OutlinedButton(onClick = onPickTime, enabled = !timeLocked, modifier = Modifier.testTag("entry-time")) { Text(formatTime(local.time.hour, local.time.minute)) }
            }

            OutlinedTextField(
                state = field,
                inputTransformation = textCap,
                label = { Text(stringResource(Res.string.note)) },
                supportingText = { Text(stringResource(Res.string.editor_token_hint)) },
                outputTransformation = highlighting,
                // The view model ignores edits while a save runs or is being checked.
                readOnly = state.saving || state.settling,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 6, maxHeightInLines = 12),
                modifier = Modifier.fillMaxWidth().testTag("entry-text"),
            )

            MoodFaces(selected = state.mood?.let { Face.nearest(it.valence) }, onSelect = {
                onMood(Mood(it.valence, state.mood?.energy))
            })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EnergyStep.entries.forEach { step ->
                    val selected = state.mood?.energy?.let { EnergyStep.nearest(it) } == step
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val m = state.mood ?: return@FilterChip
                            onMood(Mood(m.valence, if (selected) null else step.energy))
                        },
                        label = { Text(step.label()) },
                    )
                }
            }
            if (state.trackers.isNotEmpty()) {
                Text(stringResource(Res.string.editor_tracked), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.trackers.forEach { t ->
                        AssistChip(onClick = {}, enabled = false, label = {
                            Text(buildString {
                                append(t.emoji).append(' ').append(t.tag)
                                t.value?.let { append(' ').append(formatValue(it)) }
                            })
                        })
                    }
                }
            }
            if (state.withPeople.isNotEmpty()) {
                Text(stringResource(Res.string.editor_with, state.withPeople.joinToString { it.displayName }), style = MaterialTheme.typography.bodyMedium)
            }

            PhotoRow(
                photos = state.photos,
                adding = state.addingPhotos || state.restoringPhotos,
                enabled = state.photosEditable,
                onAdd = onAddPhotos,
                onRemove = onRemovePhoto,
            )

            state.error?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }

            Button(onClick = onSave, enabled = state.canSave, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(stringResource(Res.string.save))
            }
        }
    }
}

@Composable
private fun LongEntryEditor(
    state: EntryEditorUiState,
    field: TextFieldState,
    textCap: InputTransformation,
    highlighting: OutputTransformation,
    local: LocalDateTime,
    timeLocked: Boolean,
    onBack: () -> Unit,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
    onDelete: () -> Unit,
    onMood: (Mood) -> Unit,
    onClearMood: () -> Unit,
    onAddPhotos: (() -> Unit)?,
    onRemovePhoto: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().imePadding()) {
        FormHeader(
            closeText = stringResource(Res.string.checkin_close),
            onClose = onBack,
            closeModifier = Modifier.testTag("editor-close"),
        ) {
            // With large text the chips scroll rather than squeeze out ⋮, the only way to Delete.
            Row(
                modifier = Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Spacing.item),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AssistChip(
                    onClick = onPickDate,
                    enabled = !timeLocked,
                    label = { Text(formatEntryDate(local.date, state.today)) },
                    modifier = Modifier.testTag("entry-date"),
                )
                AssistChip(
                    onClick = onPickTime,
                    enabled = !timeLocked,
                    label = { Text(formatTime(local.time.hour, local.time.minute)) },
                    modifier = Modifier.testTag("entry-time"),
                )
            }
            if (!state.isNew) {
                var menuOpen by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("editor-more")) {
                        Icon(LatticeIcons.More, contentDescription = stringResource(Res.string.more_options))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.delete)) },
                            onClick = { menuOpen = false; onDelete() },
                            modifier = Modifier.testTag("editor-delete"),
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.screen),
        ) {
            OutlinedTextField(
                state = field,
                inputTransformation = textCap,
                placeholder = { Text(stringResource(Res.string.composer_placeholder)) },
                supportingText = { Text(stringResource(Res.string.editor_token_hint)) },
                outputTransformation = highlighting,
                // The view model ignores edits while a save runs or is being checked.
                readOnly = state.saving || state.settling,
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 6, maxHeightInLines = 12),
                modifier = Modifier.fillMaxWidth().testTag("entry-text"),
            )

            val at = if (state.saving || state.settling) null else atWord(field)
            val suggestions = at?.let { peopleMatching(state.people, it.prefix) }.orEmpty()
            if (suggestions.isNotEmpty()) {
                PersonSuggestionRows(suggestions, onPick = { person ->
                    // Bounds from now, not from the last composition: a keystroke may have come in between.
                    val word = atWord(field) ?: return@PersonSuggestionRows
                    val text = field.text
                    // A space after the handle only when none follows; the end of the text needs one.
                    val spaced = word.end >= text.length || !text[word.end].isWhitespace()
                    val insert = if (spaced) "@${person.handle} " else "@${person.handle}"
                    // edit {} skips the input transformation, so the budget is checked here: no room, no insert.
                    val proposed = StringBuilder(text.length + insert.length).append(text, 0, word.start).append(insert).append(text, word.end, text.length)
                    val cap = maxOf(DRAFT_TEXT_CAP, editorDraftEncodedLength(text, state.mood, state.occurredAt))
                    if (editorDraftEncodedLength(proposed, state.mood, state.occurredAt) <= cap) {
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
                    modifier = Modifier.testTag("editor-shows-as"),
                )
            }

            SectionCard(title = null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(Res.string.editor_mood_optional),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClearMood, enabled = state.mood != null, modifier = Modifier.testTag("editor-clear-mood")) {
                        Text(stringResource(Res.string.clear))
                    }
                }
                MoodGrid(mood = state.mood, onChange = onMood)
            }

            // The row names itself "Photos" and hides when there is nothing to show or add: no card then.
            if (onAddPhotos != null || state.photos.isNotEmpty()) {
                SectionCard(title = null) {
                    PhotoRow(
                        photos = state.photos,
                        adding = state.addingPhotos || state.restoringPhotos,
                        enabled = state.photosEditable,
                        onAdd = onAddPhotos,
                        onRemove = onRemovePhoto,
                    )
                }
            }
            Spacer(Modifier.height(Spacing.item))
        }

        PinnedSaveBar(
            saveText = stringResource(Res.string.save),
            enabled = state.canSave,
            onSave = onSave,
            error = state.error?.text(),
            errorModifier = Modifier.testTag("editor-error"),
            saveModifier = Modifier.testTag("editor-save"),
        )
    }
}

/** Keeps the editor's saved JSON draft within its Bundle budget, even for escaped text. */
private fun editorTextCap(mood: Mood?, occurredAt: Instant) = InputTransformation {
    if (changes.changeCount == 1) {
        val original = originalText.toString()
        val oldRange = changes.getOriginalRange(0)
        val newRange = changes.getRange(0)
        val current = asCharSequence()
        val before = original.substring(0, oldRange.min)
        val after = original.substring(oldRange.max)
        val inserted = current.subSequence(newRange.min, newRange.max)
        val previousEncodedLength = EditorDraft.of(original, mood, occurredAt).encode().length
        val maxEncodedLength = maxOf(DRAFT_TEXT_CAP, previousEncodedLength)
        val cut = editorInsertedTextCut(before, inserted, after, mood, occurredAt, maxEncodedLength)
        if (cut < inserted.length) replace(newRange.min, newRange.max, inserted.subSequence(0, cut))
    } else {
        val maxEncodedLength = maxOf(DRAFT_TEXT_CAP, editorDraftEncodedLength(originalText, mood, occurredAt))
        if (editorDraftEncodedLength(asCharSequence(), mood, occurredAt) > maxEncodedLength) {
            // Preserve the original buffer if an IME reports an over-budget edit as multiple changes.
            revertAllChanges()
        }
    }
}

private fun LocalDate.atUtcMidnightMillis(): Long =
    LocalDateTime(this, LocalTime(0, 0)).toInstant(TimeZone.UTC).toEpochMilliseconds()

/** The editor field's last text sent to the view model (plain, not state: reading it recomposes nothing). */
private class SentText(var value: String? = null)

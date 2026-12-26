package com.lattice.features.journal.form

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.ui.components.AddButton
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.components.PinnedSaveBar
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.photos.LocalPhotoPicker
import com.lattice.core.ui.photos.ReceivePickedPhotos
import com.lattice.core.ui.platform.NotificationAccess
import com.lattice.core.ui.platform.reducedMotion
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.entry.UnknownHandlesSheet
import com.lattice.features.journal.moment.MomentOverlay
import com.lattice.features.journal.photos.PhotoRow
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.cant_be_undone
import com.lattice.features.journal.resources.delete
import com.lattice.features.journal.resources.delete_entry_title
import com.lattice.features.journal.resources.discard
import com.lattice.features.journal.resources.discard_text
import com.lattice.features.journal.resources.discard_title
import com.lattice.features.journal.resources.form_extras_title
import com.lattice.features.journal.resources.form_pane
import com.lattice.features.journal.resources.form_trackers_and_people
import com.lattice.features.journal.resources.form_write_instead
import com.lattice.features.journal.resources.keep_editing
import com.lattice.features.journal.resources.save
import com.lattice.features.journal.resources.timeline_how_are_you
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * The form for an entry, new or saved before, opened as [start] says. [onSaved] runs after a save with the
 * entry's id and whether its text came first (a new one after its save moment, #125, whose reminder offer asks
 * for [notifications] access); [onDeleted] after a delete; [onDone] when the form closes without either, or the
 * edited entry is gone. [onPickPeople] opens the people picker with those marked so far; its choice comes
 * back as [picked], taken once ([onPickedHandled]).
 */
@Composable
fun EntryFormScreen(
    start: FormStart,
    onSaved: (id: Long, writing: Boolean) -> Unit,
    onDone: () -> Unit,
    onDeleted: (id: Long) -> Unit,
    onPickPeople: (marked: List<Long>) -> Unit,
    modifier: Modifier = Modifier,
    notifications: NotificationAccess? = null,
    picked: List<Long>? = null,
    onPickedHandled: () -> Unit = {},
    viewModel: EntryFormViewModel = koinViewModel { parametersOf(start) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The screen may come back after midnight: "today" is read again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDay() }
    val picker = LocalPhotoPicker.current
    // Picked photos come back here, even after the activity was recreated with the picker open.
    ReceivePickedPhotos(picker, viewModel::addPhotos)
    LaunchedEffect(picked) {
        if (picked != null) {
            // Kept in the saved state until the form holds it: a kill while the form is still read loses nothing.
            viewModel.setPeople(picked)
            onPickedHandled()
        }
    }
    LaunchedEffect(state.saved, state.moment, state.deleted, state.notFound) {
        val savedId = state.savedId
        when {
            state.deleted -> start.entryId?.let(onDeleted)

            state.notFound -> onDone()

            // A new entry plays its save moment first, which then closes the form.
            state.saved && savedId != null && state.moment == null -> onSaved(savedId, state.writing)
        }
    }

    EntryFormContent(
        state = state,
        actions = viewModel,
        now = viewModel.localNow(),
        today = viewModel.today(),
        onAddPhotos = picker?.let { p -> { p.pick() } },
        onPickPeople = onPickPeople,
        onClose = onDone,
        // Under the moment, the form is out of TalkBack's reach.
        modifier = if (state.moment != null) modifier.clearAndSetSemantics { } else modifier,
    )
    val savedId = state.savedId
    val moment = state.moment
    if (moment != null && savedId != null) {
        MomentOverlay(
            moment,
            viewModel.today(),
            notifications,
            onClose = { onSaved(savedId, state.writing) },
            onRemindMe = viewModel::remindMe,
            onNotNow = viewModel::notNow,
        )
    }
}

/** What the form shows under its header. */
private enum class FormStep { LOADING, HOW_ARE_YOU, PAGE }

@Composable
internal fun EntryFormContent(
    state: EntryFormUiState,
    actions: EntryFormActions,
    now: LocalDateTime,
    today: LocalDate,
    onAddPhotos: (() -> Unit)?,
    onPickPeople: (marked: List<Long>) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val field = rememberEntryText(state, actions::setText)
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    // Close and system Back ask first when something would be lost.
    val guarded = state.changed && !state.saved && !state.deleted
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = guarded,
        onBackCompleted = { confirmDiscard = true },
    )

    // The page stays once it has been shown: clearing the face that opened it takes nothing away.
    var pageShown by rememberSaveable { mutableStateOf(false) }
    val step = when {
        state.loading -> FormStep.LOADING
        pageShown || state.editing || state.writing || state.hasContent -> FormStep.PAGE
        else -> FormStep.HOW_ARE_YOU
    }
    LaunchedEffect(step) { if (step == FormStep.PAGE) pageShown = true }

    Column(modifier = modifier.fillMaxSize().imePadding()) {
        EntryFormHeader(
            onClose = { if (guarded) confirmDiscard = true else onClose() },
            // The chips show the chosen time, or now while a new entry follows the clock.
            local = state.occurredAt?.toLocalDateTime(state.zone) ?: now,
            zone = state.zone,
            today = today,
            timeEnabled = state.editable,
            onOccurredAt = actions::setOccurredAt,
            onDelete = if (state.editing) ({ confirmDelete = true }) else null,
        )

        val reduced = reducedMotion()
        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                if (reduced || initialState == FormStep.LOADING) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    (fadeIn() + slideInVertically { it / 12 }) togetherWith (fadeOut() + slideOutVertically { -it / 12 })
                }
            },
            label = "entry-form-step",
        ) { shown ->
            when (shown) {
                FormStep.LOADING -> Spacer(Modifier.fillMaxSize())

                FormStep.HOW_ARE_YOU -> HowAreYou(actions)

                FormStep.PAGE -> FormPage(
                    state = state,
                    actions = actions,
                    field = field,
                    onAddPhotos = onAddPhotos,
                    onPickPeople = { onPickPeople(state.people.filter { it.selected }.map { it.id }) },
                )
            }
        }

        // On every step: a restored save that can't be checked may have nothing to show, and Save checks again.
        PinnedSaveBar(
            saveText = stringResource(Res.string.save),
            enabled = state.canSave,
            onSave = {
                focus.clearFocus()
                keyboard?.hide()
                // The field's text now, so a keystroke from the last frame is never lost.
                actions.setText(field.text.toString())
                actions.save()
            },
            error = state.error?.text(),
            errorModifier = Modifier.testTag("form-error"),
            saveModifier = Modifier.testTag("form-save"),
        )
    }

    // A prompt opened while a save ran has nothing left to discard once the save lands (or the entry is gone).
    if (confirmDiscard && !state.saved && !state.deleted) {
        ConfirmDialog(
            title = stringResource(Res.string.discard_title),
            text = stringResource(Res.string.discard_text),
            confirmText = stringResource(Res.string.discard),
            dismissText = stringResource(Res.string.keep_editing),
            onConfirm = {
                confirmDiscard = false
                onClose()
            },
            onDismiss = { confirmDiscard = false },
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(Res.string.delete_entry_title),
            text = stringResource(Res.string.cant_be_undone),
            confirmText = stringResource(Res.string.delete),
            onConfirm = {
                confirmDelete = false
                actions.delete()
            },
            onDismiss = { confirmDelete = false },
        )
    }

    if (state.peoplePrompt.pending.isNotEmpty()) {
        UnknownHandlesSheet(
            handles = state.peoplePrompt.pending.toList(),
            adding = state.peoplePrompt.adding,
            errors = state.peoplePrompt.errors,
            onAdd = actions::addPerson,
            onSkip = actions::skipPerson,
            onDismiss = actions::dismissPending,
        )
    }
}

/** The quick way in: only the five faces, and a way past them. */
@Composable
private fun HowAreYou(actions: EntryFormActions) {
    val title = stringResource(Res.string.timeline_how_are_you)
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.screen),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() }.padding(bottom = Spacing.screen))
        MoodFaces(selected = null, onSelect = actions::selectFace, label = title)
        Spacer(Modifier.height(Spacing.screen))
        TextButton(onClick = actions::writeInstead) { Text(stringResource(Res.string.form_write_instead)) }
    }
}

/** The whole form: mood first with everything showing, or text first with trackers and people behind one button. */
@Composable
private fun FormPage(
    state: EntryFormUiState,
    actions: EntryFormActions,
    field: TextFieldState,
    onAddPhotos: (() -> Unit)?,
    onPickPeople: () -> Unit,
) {
    val pane = stringResource(Res.string.form_pane)
    // Opened by the button, or by a tap or person already there; it never closes again under the owner's hands.
    var restOpen by rememberSaveable { mutableStateOf(false) }
    val restHeld = state.board.any { it.tapped } || state.people.any { it.selected }
    LaunchedEffect(restHeld) { if (restHeld) restOpen = true }
    val showPhotos = onAddPhotos != null || state.photos.isNotEmpty()

    LazyColumn(
        // TalkBack announces the page when it grows in under the face.
        modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.screen).semantics { paneTitle = pane }.testTag("form-page"),
        verticalArrangement = Arrangement.spacedBy(Spacing.item),
    ) {
        if (state.writing) {
            item(key = "text") { EntryTextField(state, field, minLines = 6) }
            item(key = "mood") { MoodCard(state, actions) }
            if (showPhotos) item(key = "photos") { SectionCard(title = null) { FormPhotos(state, actions, onAddPhotos) } }
            if (restOpen || restHeld) {
                trackersAndPeople(state, actions, onPickPeople)
            } else {
                item(key = "rest") { AddButton(stringResource(Res.string.form_trackers_and_people), onClick = { restOpen = true }) }
            }
        } else {
            item(key = "mood") { MoodCard(state, actions) }
            trackersAndPeople(state, actions, onPickPeople)
            item(key = "text") {
                SectionCard(title = stringResource(Res.string.form_extras_title)) {
                    EntryTextField(state, field, minLines = 2)
                    FormPhotos(state, actions, onAddPhotos)
                }
            }
        }
        item(key = "list-bottom-space") { Spacer(Modifier.height(Spacing.item)) }
    }
}

private fun LazyListScope.trackersAndPeople(state: EntryFormUiState, actions: EntryFormActions, onPickPeople: () -> Unit) {
    if (state.board.isNotEmpty()) item(key = "trackers") { TrackersCard(state, actions) }
    item(key = "people") { PeopleCard(state, actions, onPickPeople) }
}

@Composable
private fun FormPhotos(state: EntryFormUiState, actions: EntryFormActions, onAdd: (() -> Unit)?) {
    PhotoRow(photos = state.photos, adding = state.addingPhotos, enabled = state.editable, onAdd = onAdd, onRemove = actions::removePhoto)
}

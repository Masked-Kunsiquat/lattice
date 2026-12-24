package com.lattice.features.journal.checkin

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.components.PersonSuggestionRows
import com.lattice.core.ui.components.PinnedSaveBar
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.TrackerTile
import com.lattice.core.ui.platform.NotificationAccess
import com.lattice.core.ui.platform.reducedMotion
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.core.ui.components.peopleMatching
import com.lattice.features.journal.moment.MomentOverlay
import com.lattice.features.journal.photos.LocalPhotoPicker
import com.lattice.features.journal.photos.PhotoRow
import com.lattice.features.journal.photos.ReceivePickedPhotos
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.checkin_close
import com.lattice.features.journal.resources.cant_be_undone
import com.lattice.features.journal.resources.delete
import com.lattice.features.journal.resources.delete_check_in_title
import com.lattice.features.journal.resources.discard
import com.lattice.features.journal.resources.discard_text
import com.lattice.features.journal.resources.discard_title
import com.lattice.features.journal.resources.keep_editing
import com.lattice.features.journal.entry.EntryFormHeader
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import com.lattice.features.journal.resources.checkin_discard
import com.lattice.features.journal.resources.checkin_discard_text
import com.lattice.features.journal.resources.checkin_discard_title
import com.lattice.features.journal.resources.checkin_energy_optional
import com.lattice.features.journal.resources.checkin_extras_title
import com.lattice.features.journal.resources.checkin_form_pane
import com.lattice.features.journal.resources.checkin_keep_editing
import com.lattice.features.journal.resources.checkin_no_people_match
import com.lattice.features.journal.resources.checkin_open_people
import com.lattice.features.journal.resources.checkin_people_search
import com.lattice.features.journal.resources.checkin_search_hint
import com.lattice.features.journal.resources.checkin_search_prompt
import com.lattice.features.journal.resources.checkin_someone_else
import com.lattice.features.journal.resources.checkin_today_so_far
import com.lattice.features.journal.resources.checkin_trackers_more
import com.lattice.features.journal.resources.checkin_trackers_title
import com.lattice.features.journal.resources.checkin_who_with
import com.lattice.features.journal.resources.contact_call
import com.lattice.features.journal.resources.contact_in_person
import com.lattice.features.journal.resources.contact_messages
import com.lattice.features.journal.resources.energy_high
import com.lattice.features.journal.resources.energy_low
import com.lattice.features.journal.resources.energy_ok
import com.lattice.features.journal.resources.note
import com.lattice.features.journal.resources.save
import com.lattice.features.journal.resources.show_done
import com.lattice.features.journal.resources.timeline_how_are_you
import com.lattice.features.journal.resources.tracker_added
import com.lattice.features.journal.resources.tracker_count_today
import com.lattice.features.journal.resources.tracker_value_today
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The check-in screen. A face from the timeline or shortcut opens the full form immediately; a
 * restored draft also keeps its face. [onDone] runs after a save moment or a confirmed close.
 * With [entryId] it edits that check-in (#162; the view model reads the same id from the route):
 * [onEdited] runs after its save (no save moment), [onDeleted] after its delete, [onDone] on a close
 * or when it no longer exists.
 */
@Composable
fun CheckInScreen(
    face: Face?,
    onDone: () -> Unit,
    onOpenPeople: () -> Unit,
    modifier: Modifier = Modifier,
    withPerson: Long? = null,
    entryId: Long? = null,
    onEdited: (Long) -> Unit = { onDone() },
    onDeleted: (Long) -> Unit = { onDone() },
    notifications: NotificationAccess? = null,
    viewModel: CheckInViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The screen may come back after midnight: "today" is read again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDay() }
    val picker = LocalPhotoPicker.current
    ReceivePickedPhotos(picker, viewModel::addPhotos)

    // A person the check-in was opened with (from Today) is marked first, once; a restored draft wins.
    LaunchedEffect(withPerson) {
        if (withPerson != null) viewModel.seedWith(withPerson)
    }
    // Preselect the route's face once. Saved, so a recreated screen doesn't undo the user's choice.
    var appliedFace by rememberSaveable { mutableStateOf<Face?>(null) }
    LaunchedEffect(face) {
        if (face != null && face != appliedFace) {
            appliedFace = face
            viewModel.selectFace(face)
        }
    }
    // A save this form made plays its moment first (#125); a restored one, or an edit's, closes at once.
    LaunchedEffect(state.saved, state.moment, state.deleted, state.notFound) {
        when {
            state.deleted && entryId != null -> onDeleted(entryId)
            state.notFound -> onDone()
            state.saved && state.editing && entryId != null -> onEdited(entryId)
            state.saved && state.moment == null -> onDone()
        }
    }

    CheckInContent(
        state = state,
        now = viewModel.localNow(),
        today = viewModel.today(),
        onFace = viewModel::selectFace,
        onEnergy = viewModel::selectEnergy,
        onTapTracker = viewModel::tapTracker,
        onResetTracker = viewModel::resetTracker,
        onTrackerValue = viewModel::setTrackerValue,
        onToggleWith = viewModel::toggleWith,
        onPickPerson = viewModel::pickPerson,
        onMode = viewModel::setMode,
        onNote = viewModel::setNote,
        onAddPhotos = picker?.let { p -> { p.pick() } },
        onRemovePhoto = viewModel::removePhoto,
        onSave = viewModel::save,
        onClose = onDone,
        onOpenPeople = onOpenPeople,
        onOccurredAt = viewModel::setOccurredAt,
        onDelete = viewModel::delete,
        // Under the moment, the form is out of TalkBack's reach.
        modifier = if (state.moment != null) modifier.clearAndSetSemantics { } else modifier,
    )
    state.moment?.let { moment ->
        MomentOverlay(moment, viewModel.today(), notifications, onClose = onDone, onRemindMe = viewModel::remindMe, onNotNow = viewModel::notNow)
    }
}

/** Leaving asks first: an edit when it differs from what was read, a new check-in when it holds anything beyond the face. */
internal fun CheckInUiState.guardsLeaving(): Boolean =
    !saved && !deleted && moment == null && (if (editing) changed else hasExtras())

/** Anything beyond the face (a moved time included): leaving a new check-in then asks first (Close and system Back). */
internal fun CheckInUiState.hasExtras(): Boolean =
    occurredAt != null || energy != null || addingPhotos || board.any { it.active || it.count > 0 || it.value != null } ||
        people.any { it.selected && !(it.id == seededWith && it.mode == null) } || note.isNotBlank() || photos.isNotEmpty()

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CheckInContent(
    state: CheckInUiState,
    now: LocalDateTime,
    today: LocalDate,
    onFace: (Face) -> Unit,
    onEnergy: (EnergyStep?) -> Unit,
    onTapTracker: (Long) -> Unit,
    onResetTracker: (Long) -> Unit,
    onTrackerValue: (Long, Double?) -> Unit,
    onToggleWith: (Long) -> Unit,
    onPickPerson: (Long) -> Unit,
    onMode: (Long, ContactMode?) -> Unit,
    onNote: (String) -> Unit,
    onAddPhotos: (() -> Unit)?,
    onRemovePhoto: (String) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    onOpenPeople: () -> Unit,
    modifier: Modifier = Modifier,
    onOccurredAt: (Instant) -> Unit = {},
    onDelete: () -> Unit = {},
) {
    var showDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var showPeopleSearch by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var trackersExpanded by rememberSaveable { mutableStateOf(false) }
    var valueTrackerOpen by rememberSaveable { mutableStateOf<Long?>(null) }

    fun requestClose() {
        if (state.guardsLeaving()) showDiscard = true else onClose()
    }

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = state.guardsLeaving(),
        onBackCompleted = { showDiscard = true },
    )

    Column(
        modifier = modifier.fillMaxSize().imePadding(),
    ) {
        // The chips show the chosen time, or now while a new check-in follows the clock.
        EntryFormHeader(
            closeText = stringResource(Res.string.checkin_close),
            onClose = ::requestClose,
            local = state.occurredAt?.toLocalDateTime(state.zone) ?: now,
            zone = state.zone,
            today = today,
            timeEnabled = state.timeEditable,
            onOccurredAt = onOccurredAt,
            onDelete = if (state.editing) ({ confirmDelete = true }) else null,
            tagPrefix = "checkin",
        )

        val reduced = reducedMotion()
        AnimatedContent(
            // An edit always shows the whole page (its face comes with the read).
            targetState = state.face != null || state.editing,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                if (reduced) EnterTransition.None togetherWith ExitTransition.None
                else (fadeIn() + slideInVertically { it / 12 }) togetherWith
                    (fadeOut() + slideOutVertically { -it / 12 })
            },
            label = "check-in-mood-step",
        ) { hasFace ->
            if (!hasFace) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.screen),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(Res.string.timeline_how_are_you),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() }.padding(bottom = Spacing.screen),
                    )
                    MoodFaces(selected = state.face, onSelect = onFace, label = stringResource(Res.string.timeline_how_are_you))
                }
            } else {
                CheckInForm(
                    state = state,
                    onFace = onFace,
                    onEnergy = onEnergy,
                    onTapTracker = onTapTracker,
                    onResetTracker = onResetTracker,
                    onTrackerValue = onTrackerValue,
                    onToggleWith = onToggleWith,
                    onMode = onMode,
                    onNote = onNote,
                    onAddPhotos = onAddPhotos,
                    onRemovePhoto = onRemovePhoto,
                    onOpenSearch = { showPeopleSearch = true; searchText = "" },
                    trackersExpanded = trackersExpanded,
                    onToggleTrackersExpanded = { trackersExpanded = !trackersExpanded },
                    valueTrackerOpen = valueTrackerOpen,
                    onValueTrackerOpen = { valueTrackerOpen = it },
                )
            }
        }

        // Above Save on both steps: a restored save that can't be checked has no face, so no page.
        PinnedSaveBar(
            saveText = stringResource(Res.string.save),
            enabled = state.canSave,
            onSave = onSave,
            error = state.error?.text(),
            errorModifier = Modifier.testTag("checkin-error"),
            saveModifier = Modifier.testTag("checkin-save"),
        )
    }

    // A prompt opened while a save ran has nothing left to discard once the save lands (or the check-in is gone).
    if (showDiscard && !state.saved && !state.deleted) {
        if (state.editing) {
            ConfirmDialog(
                title = stringResource(Res.string.discard_title),
                text = stringResource(Res.string.discard_text),
                confirmText = stringResource(Res.string.discard),
                dismissText = stringResource(Res.string.keep_editing),
                onConfirm = { showDiscard = false; onClose() },
                onDismiss = { showDiscard = false },
            )
        } else {
            ConfirmDialog(
                title = stringResource(Res.string.checkin_discard_title),
                text = stringResource(Res.string.checkin_discard_text),
                confirmText = stringResource(Res.string.checkin_discard),
                dismissText = stringResource(Res.string.checkin_keep_editing),
                onConfirm = { showDiscard = false; onClose() },
                onDismiss = { showDiscard = false },
            )
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(Res.string.delete_check_in_title),
            text = stringResource(Res.string.cant_be_undone),
            confirmText = stringResource(Res.string.delete),
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }

    if (showPeopleSearch) {
        PeopleSearchDialog(
            people = state.searchablePeople,
            query = searchText,
            onQueryChange = { searchText = it },
            onPick = { person ->
                // The view model marks them (keeping an existing mark) and keeps them on the chips.
                onPickPerson(person.id)
                showPeopleSearch = false
            },
            onOpenPeople = { showPeopleSearch = false; onOpenPeople() },
            onDismiss = { showPeopleSearch = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CheckInForm(
    state: CheckInUiState,
    onFace: (Face) -> Unit,
    onEnergy: (EnergyStep?) -> Unit,
    onTapTracker: (Long) -> Unit,
    onResetTracker: (Long) -> Unit,
    onTrackerValue: (Long, Double?) -> Unit,
    onToggleWith: (Long) -> Unit,
    onMode: (Long, ContactMode?) -> Unit,
    onNote: (String) -> Unit,
    onAddPhotos: (() -> Unit)?,
    onRemovePhoto: (String) -> Unit,
    onOpenSearch: () -> Unit,
    trackersExpanded: Boolean,
    onToggleTrackersExpanded: () -> Unit,
    valueTrackerOpen: Long?,
    onValueTrackerOpen: (Long?) -> Unit,
) {
    val pane = stringResource(Res.string.checkin_form_pane)
    LazyColumn(
        // TalkBack announces the page when it grows in under the face.
        modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.screen).semantics { paneTitle = pane },
        verticalArrangement = Arrangement.spacedBy(Spacing.item),
    ) {
        item(key = "mood") {
            SectionCard(title = stringResource(Res.string.timeline_how_are_you)) {
                MoodFaces(selected = state.face, onSelect = onFace, label = stringResource(Res.string.timeline_how_are_you), dimOthers = true)
            }
        }
        item(key = "energy") {
            SectionCard(title = stringResource(Res.string.checkin_energy_optional)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                    EnergyStep.entries.forEach { step ->
                        FilterChip(
                            selected = state.energy == step,
                            onClick = { onEnergy(if (state.energy == step) null else step) },
                            label = { Text(step.label()) },
                        )
                    }
                }
            }
        }
        if (state.board.isNotEmpty()) {
            item(key = "trackers") {
                // A tracker past the first 7 that already holds a tap (a restored draft, an edit's off-board
                // tile) opens the rest, and they stay open when that tap is undone.
                val hiddenHoldsTap = state.board.drop(TRACKERS_SHOWN).any { it.active || it.count > 0 || it.value != null }
                LaunchedEffect(hiddenHoldsTap) { if (hiddenHoldsTap && !trackersExpanded) onToggleTrackersExpanded() }
                val showAll = trackersExpanded || state.board.size <= TRACKERS_SHOWN || hiddenHoldsTap
                val visible = if (showAll) state.board else state.board.take(TRACKERS_SHOWN)
                SectionCard(title = stringResource(Res.string.checkin_trackers_title)) {
                    if (state.earlierToday.isNotEmpty()) {
                        // What today's earlier check-ins and entries logged; a count adds this check-in's taps.
                        Text(
                            stringResource(Res.string.checkin_today_so_far, state.earlierToday.joinToString(" · ") { it.describe() }),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("earlier-today"),
                        )
                    }
                    visible.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                            row.forEach { tracker ->
                                TrackerTile(
                                    emoji = tracker.emoji,
                                    label = tracker.displayLabel(),
                                    detail = tracker.detailText(),
                                    selected = tracker.active || tracker.count > 0 || tracker.value != null,
                                    onClick = {
                                        if (tracker.kind == TrackerKind.VALUE) {
                                            onValueTrackerOpen(if (valueTrackerOpen == tracker.id) null else tracker.id)
                                        } else onTapTracker(tracker.id)
                                    },
                                    // A long press drops this check-in's tap, as before the redesign.
                                    onLongClick = {
                                        onResetTracker(tracker.id)
                                        if (valueTrackerOpen == tracker.id) onValueTrackerOpen(null)
                                    },
                                    modifier = Modifier.weight(1f).testTag("tracker-${tracker.id}"),
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                        row.firstOrNull { it.id == valueTrackerOpen && it.kind == TrackerKind.VALUE }?.let { tracker ->
                            ValueField(tracker, onValue = { onTrackerValue(tracker.id, it) })
                        }
                    }
                    if (!showAll) {
                        val count = state.board.size - TRACKERS_SHOWN
                        OutlinedButton(
                            onClick = onToggleTrackersExpanded,
                            modifier = Modifier.fillMaxWidth().testTag("tracker-more"),
                        ) { Text(pluralStringResource(Res.plurals.checkin_trackers_more, count, count)) }
                    }
                }
            }
        }
        item(key = "people") {
            SectionCard(title = stringResource(Res.string.checkin_who_with)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.tight), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                    state.people.forEach { person ->
                        FilterChip(selected = person.selected, onClick = { onToggleWith(person.id) }, label = { Text(person.name) })
                    }
                    AssistChip(
                        onClick = onOpenSearch,
                        label = { Text(stringResource(Res.string.checkin_someone_else)) },
                        modifier = Modifier.testTag("people-open-search"),
                    )
                }
                state.people.filter { it.selected }.forEach { person ->
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.tight),
                        verticalArrangement = Arrangement.spacedBy(Spacing.tight),
                        itemVerticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(person.name, style = MaterialTheme.typography.bodyMedium)
                        ContactMode.entries.forEach { mode ->
                            FilterChip(
                                selected = person.mode == mode,
                                onClick = { onMode(person.id, if (person.mode == mode) null else mode) },
                                label = { Text(mode.label()) },
                            )
                        }
                    }
                }
            }
        }
        item(key = "extras") {
            SectionCard(title = stringResource(Res.string.checkin_extras_title)) {
                OutlinedTextField(
                    value = state.note,
                    onValueChange = onNote,
                    label = { Text(stringResource(Res.string.note)) },
                    modifier = Modifier.fillMaxWidth().testTag("checkin-note"),
                    minLines = 2,
                )
                PhotoRow(photos = state.photos, adding = state.addingPhotos, enabled = state.photosEditable, onAdd = onAddPhotos, onRemove = onRemovePhoto)
            }
        }
        item(key = "list-bottom-space") { Spacer(Modifier.heightIn(min = Spacing.item)) }
    }
}

@Composable
private fun PeopleSearchDialog(
    people: List<PersonSummary>,
    query: String,
    onQueryChange: (String) -> Unit,
    onPick: (PersonSummary) -> Unit,
    onOpenPeople: () -> Unit,
    onDismiss: () -> Unit,
) {
    val matches = remember(people, query) { peopleMatching(people, query.trim(), limit = people.size) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(Spacing.screen),
                verticalArrangement = Arrangement.spacedBy(Spacing.item),
            ) {
                Text(stringResource(Res.string.checkin_people_search), style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    label = { Text(stringResource(Res.string.checkin_search_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("people-search"),
                )
                when {
                    query.isBlank() -> Text(stringResource(Res.string.checkin_search_prompt), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    matches.isNotEmpty() -> LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        item { PersonSuggestionRows(matches, onPick = onPick) }
                    }
                    else -> {
                        Text(stringResource(Res.string.checkin_no_people_match), modifier = Modifier.testTag("people-no-match"))
                        TextButton(onClick = onOpenPeople, modifier = Modifier.testTag("people-open-tab")) {
                            Text(stringResource(Res.string.checkin_open_people))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(Res.string.show_done)) }
                }
            }
        }
    }
}

private const val TRACKERS_SHOWN = 7

private fun BoardTracker.displayLabel(): String = when {
    kind == TrackerKind.VALUE && value != null -> listOfNotNull(formatValue(value), unit).joinToString(" ")
    else -> label
}

@Composable
private fun BoardTracker.detailText(): String? = when (kind) {
    TrackerKind.TOGGLE -> if (active) stringResource(Res.string.tracker_added) else null
    TrackerKind.COUNT -> if (count > 0) pluralStringResource(Res.plurals.tracker_count_today, count, count) else null
    TrackerKind.VALUE -> if (value != null) stringResource(Res.string.tracker_value_today) else null
}

@Composable
private fun ValueField(tracker: BoardTracker, onValue: (Double?) -> Unit) {
    // Local text so partial input ("1.") isn't rewritten by the parsed value.
    var text by remember(tracker.id) { mutableStateOf(tracker.value?.let(::formatValue).orEmpty()) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onValue(it.trim().toDoubleOrNull())
        },
        label = { Text(listOfNotNull(tracker.label, tracker.unit).joinToString(" · ")) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag("tracker-value-${tracker.id}"),
    )
}

/** "☕ Coffee ×3", "🍷 Alcohol", "😴 Sleep 7 h". */
internal fun EarlierTracker.describe(): String = buildString {
    append(emoji).append(' ').append(label)
    when (kind) {
        TrackerKind.COUNT -> amount?.let { append(" ×").append(formatValue(it)) }
        TrackerKind.VALUE -> amount?.let { append(' ').append(formatValue(it)); unit?.let { u -> append(' ').append(u) } }
        TrackerKind.TOGGLE -> Unit
    }
}

internal fun formatValue(v: Double): String = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()

@Composable
internal fun EnergyStep.label() = when (this) {
    EnergyStep.LOW -> stringResource(Res.string.energy_low)
    EnergyStep.OK -> stringResource(Res.string.energy_ok)
    EnergyStep.HIGH -> stringResource(Res.string.energy_high)
}

@Composable
private fun ContactMode.label() = when (this) {
    ContactMode.IN_PERSON -> stringResource(Res.string.contact_in_person)
    ContactMode.CALL -> stringResource(Res.string.contact_call)
    ContactMode.MESSAGES -> stringResource(Res.string.contact_messages)
}

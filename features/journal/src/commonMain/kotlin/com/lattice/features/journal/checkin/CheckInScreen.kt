package com.lattice.features.journal.checkin

import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.platform.NotificationAccess
import com.lattice.core.ui.text.text
import com.lattice.features.journal.moment.MomentOverlay
import com.lattice.features.journal.photos.LocalPhotoPicker
import com.lattice.features.journal.photos.ReceivePickedPhotos
import com.lattice.features.journal.photos.PhotoRow
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.checkin_add_note
import com.lattice.features.journal.resources.checkin_energy
import com.lattice.features.journal.resources.checkin_more_people
import com.lattice.features.journal.resources.checkin_today_so_far
import com.lattice.features.journal.resources.checkin_who_with
import com.lattice.features.journal.resources.contact_call
import com.lattice.features.journal.resources.contact_in_person
import com.lattice.features.journal.resources.contact_messages
import com.lattice.features.journal.resources.energy_high
import com.lattice.features.journal.resources.energy_low
import com.lattice.features.journal.resources.energy_ok
import com.lattice.features.journal.resources.note
import com.lattice.features.journal.resources.people_with
import com.lattice.features.journal.resources.save
import com.lattice.features.journal.resources.show_done
import com.lattice.features.journal.resources.timeline_how_are_you
import com.lattice.features.journal.resources.timeline_today
import org.jetbrains.compose.resources.stringResource

/**
 * The check-in screen. [face] preselects a mood (from the timeline's face row or the shortcut),
 * so the fastest path is one tap plus Save. [onDone] runs once the check-in is saved, after its save
 * moment (#125). [notifications] is what the moment's reminder offer asks for access with.
 */
@Composable
fun CheckInScreen(
    face: Face?,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    notifications: NotificationAccess? = null,
    viewModel: CheckInViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The screen may come back after midnight: "today" is read again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDay() }
    val picker = LocalPhotoPicker.current
    // Picked photos come back here, even after the activity was recreated with the picker open.
    ReceivePickedPhotos(picker, viewModel::addPhotos)

    // Preselect the route's face once. Saved, so a recreated screen doesn't undo the user's choice.
    var appliedFace by rememberSaveable { mutableStateOf<Face?>(null) }
    LaunchedEffect(face) {
        if (face != null && face != appliedFace) {
            appliedFace = face
            viewModel.selectFace(face)
        }
    }
    // A save this form made plays its moment first (#125); a restored one closes at once.
    LaunchedEffect(state.saved, state.moment) {
        if (state.saved && state.moment == null) onDone()
    }

    CheckInContent(
        state = state,
        onFace = viewModel::selectFace,
        onEnergy = viewModel::selectEnergy,
        onTapTracker = viewModel::tapTracker,
        onResetTracker = viewModel::resetTracker,
        onTrackerValue = viewModel::setTrackerValue,
        onToggleWith = viewModel::toggleWith,
        onMode = viewModel::setMode,
        onNote = viewModel::setNote,
        onAddPhotos = picker?.let { p -> { p.pick() } },
        onRemovePhoto = viewModel::removePhoto,
        onSave = viewModel::save,
        // Under the moment, the form is out of TalkBack's reach.
        modifier = if (state.moment != null) modifier.clearAndSetSemantics { } else modifier,
    )
    state.moment?.let { moment ->
        MomentOverlay(moment, viewModel.today(), notifications, onClose = onDone, onRemindMe = viewModel::remindMe, onNotNow = viewModel::notNow)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CheckInContent(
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
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAllPeople by rememberSaveable { mutableStateOf(false) }
    var noteOpen by rememberSaveable { mutableStateOf(false) }
    var valueTrackerOpen by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(Res.string.timeline_how_are_you), style = MaterialTheme.typography.headlineSmall)
        MoodFaces(selected = state.face, onSelect = onFace)

        Text(stringResource(Res.string.checkin_energy), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EnergyStep.entries.forEach { step ->
                FilterChip(
                    selected = state.energy == step,
                    onClick = { onEnergy(if (state.energy == step) null else step) },
                    label = { Text(step.label()) },
                )
            }
        }

        if (state.board.isNotEmpty()) {
            Text(stringResource(Res.string.timeline_today), style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.board.forEach { t ->
                    TrackerChip(
                        tracker = t,
                        onTap = {
                            if (t.kind == TrackerKind.VALUE) {
                                valueTrackerOpen = if (valueTrackerOpen == t.id) null else t.id
                            } else {
                                onTapTracker(t.id)
                            }
                        },
                        onLongPress = { onResetTracker(t.id) },
                    )
                }
            }
            state.board.firstOrNull { it.id == valueTrackerOpen && it.kind == TrackerKind.VALUE }?.let { t ->
                ValueField(t, onValue = { onTrackerValue(t.id, it) })
            }
            if (state.earlierToday.isNotEmpty()) {
                // What today's earlier check-ins and entries logged; a count adds this check-in's taps.
                Text(
                    stringResource(Res.string.checkin_today_so_far, state.earlierToday.joinToString(" · ") { it.describe() }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("earlier-today"),
                )
            }
        }

        if (state.allPeople.isNotEmpty()) {
            Text(stringResource(Res.string.people_with), style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.people.forEach { p ->
                    FilterChip(selected = p.selected, onClick = { onToggleWith(p.id) }, label = { Text(p.name) })
                }
                if (state.allPeople.size > state.people.size) {
                    AssistChip(onClick = { showAllPeople = true }, label = { Text(stringResource(Res.string.checkin_more_people)) })
                }
            }
            state.people.filter { it.selected }.forEach { p ->
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(p.name, style = MaterialTheme.typography.bodyMedium)
                    ContactMode.entries.forEach { mode ->
                        FilterChip(
                            selected = p.mode == mode,
                            onClick = { onMode(p.id, if (p.mode == mode) null else mode) },
                            label = { Text(mode.label()) },
                        )
                    }
                }
            }
        }

        if (noteOpen || state.note.isNotEmpty()) {
            OutlinedTextField(
                value = state.note,
                onValueChange = onNote,
                label = { Text(stringResource(Res.string.note)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
            )
        } else {
            TextButton(onClick = { noteOpen = true }) { Text(stringResource(Res.string.checkin_add_note)) }
        }

        PhotoRow(photos = state.photos, adding = state.addingPhotos, enabled = state.photosEditable, onAdd = onAddPhotos, onRemove = onRemovePhoto)

        state.error?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }

        Button(onClick = onSave, enabled = state.canSave, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Text(stringResource(Res.string.save))
        }
    }

    if (showAllPeople) {
        AlertDialog(
            onDismissRequest = { showAllPeople = false },
            confirmButton = { TextButton(onClick = { showAllPeople = false }) { Text(stringResource(Res.string.show_done)) } },
            title = { Text(stringResource(Res.string.checkin_who_with)) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.allPeople, key = { it.id }) { p ->
                        FilterChip(selected = p.selected, onClick = { onToggleWith(p.id) }, label = { Text(p.name) })
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackerChip(tracker: BoardTracker, onTap: () -> Unit, onLongPress: () -> Unit) {
    val text = buildString {
        append(tracker.emoji).append(' ').append(tracker.label)
        when (tracker.kind) {
            TrackerKind.COUNT -> if (tracker.count > 0) append(" ×").append(tracker.count)
            TrackerKind.VALUE -> tracker.value?.let { append(' ').append(formatValue(it)); tracker.unit?.let { u -> append(' ').append(u) } }
            TrackerKind.TOGGLE -> Unit
        }
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (tracker.active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (tracker.active) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
        ),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp))
    }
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
        modifier = Modifier.fillMaxWidth(),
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

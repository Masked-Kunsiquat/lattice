package com.lattice.features.journal.entry.read

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.mood.Face
import com.lattice.core.data.model.PersonRef
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.components.emoji
import com.lattice.core.ui.text.text
import com.lattice.features.journal.checkin.formatValue
import com.lattice.features.journal.entry.formatDate
import com.lattice.features.journal.entry.formatTime
import com.lattice.features.journal.entry.highlightTokens
import com.lattice.features.journal.entry.rememberTokenColors
import com.lattice.features.journal.photos.PhotoGrid
import com.lattice.features.journal.photos.PhotoSlot
import com.lattice.features.journal.photos.ThumbnailSlot
import kotlinx.coroutines.flow.first
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.cancel
import com.lattice.features.journal.resources.edit
import com.lattice.features.journal.resources.entry_kind_check_in
import com.lattice.features.journal.resources.entry_title
import com.lattice.features.journal.resources.find_details
import com.lattice.features.journal.resources.people_mentioned
import com.lattice.features.journal.resources.people_with
import com.lattice.features.journal.resources.save_to
import com.lattice.features.journal.resources.sentence_select
import org.jetbrains.compose.resources.stringResource

/**
 * The read view of entry [id]. [suggest] comes from the route; [suggestAgain] is set by the editor
 * after an edit is saved and cleared through [onSuggestAgainHandled]. Leaves via [onBack] when the
 * entry is gone (deleted in the editor). [onOpenPhoto] opens the viewer at a photo's index.
 */
@Composable
fun EntryScreen(
    id: Long,
    suggest: Boolean,
    suggestAgain: Boolean,
    onSuggestAgainHandled: () -> Unit,
    onEdit: () -> Unit,
    onOpenPerson: (Long) -> Unit,
    onOpenPhoto: (index: Int) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: EntryViewModel = koinViewModel(),
) {
    LaunchedEffect(id) { viewModel.open(id, suggest) }
    LaunchedEffect(suggestAgain) {
        if (suggestAgain) {
            viewModel.requestSuggest()
            onSuggestAgainHandled()
        }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Leave only while this destination is on screen: a read view under another screen (the entry
    // was deleted from a person's history) pops itself once it is resumed again, not before.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.notFound, lifecycle) {
        if (!state.notFound) return@LaunchedEffect
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        onBack()
    }
    // Suggestions only run while Lattice is on screen: leaving the read view (another screen on
    // top, the app in the background) stops a search; the card then offers Try again.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.stopSuggestions() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.resumeSuggestions() }
    EntryContent(
        state = state,
        onBack = onBack,
        onEdit = onEdit,
        onOpenPerson = onOpenPerson,
        onOpenPhoto = onOpenPhoto,
        onSaveTo = viewModel::saveTo,
        onFindDetails = viewModel::findDetails,
        onMessageShown = viewModel::messageShown,
        cardActions = remember(viewModel) {
            SuggestionCardActions(
                onSave = viewModel::saveSuggestion,
                onDismiss = viewModel::dismissSuggestion,
                onDismissCard = viewModel::dismissCard,
                onTryAgain = viewModel::findDetails,
            )
        },
        modifier = modifier,
    )
}

/**
 * The entry, read-only: time, mood, trackers, people, then the text as sentences and the photos
 * (three to a row; a tap calls [onOpenPhoto]). Long-press a sentence to select it and offer
 * "Save to…"; ✎ opens the editor. [photo] draws one thumbnail (a seam for tests).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun EntryContent(
    state: EntryUiState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenPerson: (Long) -> Unit,
    onSaveTo: (sentence: String, personId: Long, target: SaveTarget, text: String, onResult: (saved: Boolean) -> Unit) -> Unit,
    onFindDetails: () -> Unit,
    onMessageShown: () -> Unit,
    modifier: Modifier = Modifier,
    cardActions: SuggestionCardActions = SuggestionCardActions({ _, _, _, _ -> }, { _, _ -> }, {}, {}),
    onOpenPhoto: (index: Int) -> Unit = {},
    photo: PhotoSlot = ThumbnailSlot,
) {
    var selected by rememberSaveable(state.entry?.text) { mutableStateOf<Int?>(null) }
    var saving by rememberSaveable { mutableStateOf<String?>(null) }
    // Which sheet is open: every opening is a new one, so a save finishing late closes only the
    // sheet it was submitted from, never one opened after it (even for the same sentence).
    var sheet by rememberSaveable { mutableStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    // Resolved once: the snackbar shows text, and an empty first read is never shown.
    val messageText = state.message?.text()
    LaunchedEffect(messageText) {
        val m = messageText?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        // Acknowledge only once shown: clearing first would change this key and cancel the snackbar.
        snackbar.showSnackbar(m)
        onMessageShown()
    }
    val scheme = MaterialTheme.colorScheme
    val colors = rememberTokenColors()

    SubPageScaffold(
        modifier = modifier,
        title = if (state.entry?.kind == EntryKind.CHECKIN) stringResource(Res.string.entry_kind_check_in) else stringResource(Res.string.entry_title),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            val index = selected
            if (index != null && index in state.sentences.indices) {
                BottomAppBar(windowInsets = WindowInsets(0)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { selected = null }) { Text(stringResource(Res.string.cancel)) }
                        TextButton(onClick = { sheet++; saving = state.sentences[index] }) { Text(stringResource(Res.string.save_to)) }
                    }
                }
            }
        },
        actions = {
            val editLabel = stringResource(Res.string.edit)
            if (state.showFindDetails) {
                TextButton(
                    onClick = onFindDetails,
                    enabled = state.canFindDetails,
                    modifier = Modifier.testTag("find-details"),
                ) { Text(stringResource(Res.string.find_details)) }
            }
            TextButton(
                onClick = onEdit,
                enabled = state.entry != null,
                modifier = Modifier.testTag("edit").semantics { contentDescription = editLabel },
            ) { Text("✎") }
        },
    ) { padding ->
        val entry = state.entry ?: return@SubPageScaffold
        val local = entry.occurredAt.toLocalDateTime(state.zone)
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                entry.mood?.let { Text(Face.nearest(it.valence).emoji(), style = MaterialTheme.typography.titleLarge) }
                Text(
                    "${formatDate(local.date)} · ${formatTime(local.time.hour, local.time.minute)}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (entry.trackers.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    entry.trackers.forEach { t ->
                        AssistChip(onClick = {}, enabled = false, label = {
                            Text(buildString {
                                append(t.emoji).append(' ').append(t.tag)
                                t.value?.let { append(' ').append(formatValue(it)) }
                            })
                        })
                    }
                }
            }
            PeopleRow(stringResource(Res.string.people_with), "with", entry.withPeople, onOpenPerson)
            PeopleRow(stringResource(Res.string.people_mentioned), "mentioned", entry.mentioned, onOpenPerson)
            SuggestionCard(state.card, state.saveTargets, cardActions)

            val selectLabel = stringResource(Res.string.sentence_select)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.sentences.forEachIndexed { i, sentence ->
                    val isSelected = selected == i
                    Text(
                        text = remember(sentence, colors) { highlightTokens(sentence, colors) },
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sentence-$i")
                            .then(
                                if (isSelected) Modifier.background(scheme.secondaryContainer, RoundedCornerShape(4.dp))
                                else Modifier,
                            )
                            .combinedClickable(
                                onClick = { if (selected != null) selected = if (isSelected) null else i },
                                onLongClick = { selected = i },
                                onLongClickLabel = selectLabel,
                            )
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
            PhotoGrid(entry.photos, onOpenPhoto, photo)
        }
    }

    saving?.let { sentence ->
        key(sheet) {
            SaveToSheet(
                sentence = sentence,
                people = state.people,
                categories = state.categories,
                isSaving = { person -> SaveRequest.Sentence(person, sentence) in state.savesInFlight },
                // The sheet (and its draft) stays until the save succeeds; a failure only shows the message.
                onSave = { person, target, text, done ->
                    val submittedFrom = sheet
                    onSaveTo(sentence, person, target, text) { saved ->
                        done(saved)
                        if (sheetClosesAfterSave(saved, submittedFrom, current = sheet, open = saving != null)) {
                            saving = null
                            selected = null
                        }
                    }
                },
                onDismiss = { saving = null },
            )
        }
    }
}

/** A save closes its sheet only if it succeeded and that sheet is still the one open. */
internal fun sheetClosesAfterSave(saved: Boolean, submittedFrom: Int, current: Int, open: Boolean): Boolean =
    saved && open && submittedFrom == current

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeopleRow(label: String, tag: String, people: List<PersonRef>, onOpenPerson: (Long) -> Unit) {
    if (people.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        people.forEach { p ->
            AssistChip(
                onClick = { onOpenPerson(p.id) },
                label = { Text(p.displayName) },
                modifier = Modifier.testTag("person-$tag-${p.id}"),
            )
        }
    }
}

package com.lattice.features.journal.entry.read

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.db.ContactMode
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.model.PersonRef
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.tokens.renderTokens
import com.lattice.core.data.tokens.spaced
import com.lattice.core.ui.components.PersonFace
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.components.TagChip
import com.lattice.core.ui.components.face.MoodFace
import com.lattice.core.ui.components.face.carriesColour
import com.lattice.core.ui.components.label
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.loggedWhen
import com.lattice.core.ui.text.text
import com.lattice.core.ui.text.tokenText
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.LocalMoodFaceStyle
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.checkin.formatValue
import com.lattice.features.journal.entry.formatEntryDate
import com.lattice.features.journal.entry.formatTime
import com.lattice.features.journal.photos.PhotoGrid
import com.lattice.features.journal.photos.PhotoSlot
import com.lattice.features.journal.photos.ThumbnailSlot
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.cancel
import com.lattice.features.journal.resources.edit
import com.lattice.features.journal.resources.entry_energy_high
import com.lattice.features.journal.resources.entry_energy_low
import com.lattice.features.journal.resources.entry_energy_ok
import com.lattice.features.journal.resources.entry_header_when
import com.lattice.features.journal.resources.entry_kind_check_in
import com.lattice.features.journal.resources.entry_mood_energy
import com.lattice.features.journal.resources.entry_no_mood
import com.lattice.features.journal.resources.entry_people
import com.lattice.features.journal.resources.entry_person_mentioned
import com.lattice.features.journal.resources.entry_person_with
import com.lattice.features.journal.resources.entry_person_with_call
import com.lattice.features.journal.resources.entry_person_with_in_person
import com.lattice.features.journal.resources.entry_person_with_messages
import com.lattice.features.journal.resources.entry_title
import com.lattice.features.journal.resources.find_details
import com.lattice.features.journal.resources.save_to
import com.lattice.features.journal.resources.sentence_select
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * The read view of entry [id]. [suggest] comes from the route; [suggestAgain] is set by the editor
 * after an edit is saved and cleared through [onSuggestAgainHandled]. Leaves via [onBack] when the
 * entry is gone (deleted in the editor). [onEdit] gets the entry's kind: a check-in is edited in the check-in screen. [onOpenPhoto] opens the viewer at a photo's index.
 */
@Composable
fun EntryScreen(
    id: Long,
    suggest: Boolean,
    suggestAgain: Boolean,
    onSuggestAgainHandled: () -> Unit,
    onEdit: (EntryKind) -> Unit,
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
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshToday()
        viewModel.resumeSuggestions()
    }
    EntryContent(
        state = state,
        onBack = onBack,
        // ✎ is enabled only once the entry is shown, so its kind is known.
        onEdit = { state.entry?.kind?.let(onEdit) },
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

    SubPageScaffold(
        modifier = modifier,
        title = state.entry?.let { loggedWhen(it.occurredAt.toLocalDateTime(state.zone), state.today) }.orEmpty(),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            val index = selected
            if (index != null && index in state.sentences.indices) {
                BottomAppBar(windowInsets = WindowInsets(0)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { selected = null }) { Text(stringResource(Res.string.cancel)) }
                        TextButton(onClick = {
                            sheet++
                            saving = state.sentences[index]
                        }) { Text(stringResource(Res.string.save_to)) }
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
            IconButton(onClick = onEdit, enabled = state.entry != null, modifier = Modifier.testTag("edit")) {
                Icon(LatticeIcons.Edit, contentDescription = editLabel)
            }
        },
    ) { padding ->
        val entry = state.entry ?: return@SubPageScaffold
        val local = entry.occurredAt.toLocalDateTime(state.zone)
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.item),
        ) {
            EntryHeader(entry.kind, entry.mood, local, state.today)

            val selectLabel = stringResource(Res.string.sentence_select)
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                state.sentences.forEachIndexed { i, sentence ->
                    val isSelected = selected == i
                    // Shown as the timeline shows text: names for handles, no symbols or (values).
                    val shown = remember(sentence, state.names) { renderTokens(sentence, state.names) }
                    Text(
                        text = tokenText(shown),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sentence-$i")
                            .then(
                                if (isSelected) {
                                    Modifier.background(scheme.secondaryContainer, RoundedCornerShape(Spacing.tight))
                                } else {
                                    Modifier
                                },
                            )
                            .combinedClickable(
                                onClick = { if (selected != null) selected = if (isSelected) null else i },
                                onLongClick = { selected = i },
                                onLongClickLabel = selectLabel,
                            )
                            .padding(horizontal = Spacing.tight, vertical = Spacing.tight / 2),
                    )
                }
            }
            // A tracker written in the text already shows there: only tapped ones become pills.
            val tapped = entry.trackers.filter { it.source == EventSource.TAP }
            if (tapped.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.tight), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                    tapped.forEach { t ->
                        TagChip(
                            buildString {
                                append(t.emoji).append(' ').append(spaced(t.tag))
                                t.value?.let { append(' ').append(formatValue(it)) }
                            },
                        )
                    }
                }
            }
            PeopleCard(entry.withPeople, entry.mentioned, state.contactModes, onOpenPerson)
            SuggestionCard(state.card, state.saveTargets, cardActions)
            PhotoGrid(entry.photos, onOpenPhoto, photo)
        }
    }

    saving?.let { sentence ->
        key(sheet) {
            SaveToSheet(
                sentence = sentence,
                // The sheet starts from the sentence as shown ("Zoe", not "@zoe"); the raw one stays its key.
                initialText = renderTokens(sentence, state.names).text,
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

/** The header card: the face in its mood's colour, the mood and energy words, then the kind, date and time. */
@Composable
private fun EntryHeader(kind: EntryKind, mood: Mood?, local: LocalDateTime, today: LocalDate) {
    val kindWord = if (kind == EntryKind.CHECKIN) stringResource(Res.string.entry_kind_check_in) else stringResource(Res.string.entry_title)
    val whenLine = stringResource(Res.string.entry_header_when, kindWord, formatEntryDate(local.date, today), formatTime(local.hour, local.minute))
    SectionCard(title = null, modifier = Modifier.testTag("entry-header").semantics(mergeDescendants = true) {}) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item), verticalAlignment = Alignment.CenterVertically) {
            if (mood != null) {
                val face = Face.nearest(mood.valence)
                // The words say it: the face is decoration for a screen reader. A drawn face wears its own colour; Emoji gets the ring.
                if (LocalMoodFaceStyle.current.carriesColour) {
                    MoodFace(face, HEADER_FACE, Modifier.clearAndSetSemantics {})
                } else {
                    Box(
                        Modifier.clearAndSetSemantics {}.size(HEADER_FACE).border(2.dp, LocalMoodColors.current.of(face), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { MoodFace(face, EMOJI_HEADER_FACE) }
                }
                val energy = mood.energy?.let {
                    stringResource(
                        when (EnergyStep.nearest(it)) {
                            EnergyStep.LOW -> Res.string.entry_energy_low
                            EnergyStep.OK -> Res.string.entry_energy_ok
                            EnergyStep.HIGH -> Res.string.entry_energy_high
                        },
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                    Text(
                        if (energy != null) stringResource(Res.string.entry_mood_energy, face.label(), energy) else face.label(),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(whenLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                    Text(whenLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        stringResource(Res.string.entry_no_mood),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Who the entry is about: the people "with" it, in order, then those only mentioned (a person both
 * is listed once, as "with"). A mention is never contact, so it never reads as "with".
 */
@Composable
private fun PeopleCard(
    withPeople: List<PersonRef>,
    mentioned: List<PersonRef>,
    modes: Map<Long, ContactMode?>,
    onOpenPerson: (Long) -> Unit,
) {
    val onlyMentioned = mentioned.filter { m -> withPeople.none { it.id == m.id } }
    if (withPeople.isEmpty() && onlyMentioned.isEmpty()) return
    SectionCard(title = stringResource(Res.string.entry_people)) {
        withPeople.forEach { p ->
            val note = stringResource(
                when (modes[p.id]) {
                    ContactMode.IN_PERSON -> Res.string.entry_person_with_in_person
                    ContactMode.CALL -> Res.string.entry_person_with_call
                    ContactMode.MESSAGES -> Res.string.entry_person_with_messages
                    null -> Res.string.entry_person_with
                },
            )
            PersonRow(p, note, "person-with-${p.id}", onOpenPerson)
        }
        onlyMentioned.forEach { p -> PersonRow(p, stringResource(Res.string.entry_person_mentioned), "person-mentioned-${p.id}", onOpenPerson) }
    }
}

@Composable
private fun PersonRow(person: PersonRef, note: String, tag: String, onOpenPerson: (Long) -> Unit) {
    Row(
        Modifier.fillMaxWidth().testTag(tag).clickable(role = Role.Button) { onOpenPerson(person.id) },
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonFace(person.displayName, personId = person.id, size = 40.dp)
        Text(person.displayName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The header's face circle: a fixed square, so its ring is round whatever the emoji's glyph box. */
private val HEADER_FACE = 56.dp

/** The emoji inside its ring, as dp: the old 28 sp headline glyph. */
private val EMOJI_HEADER_FACE = 36.dp

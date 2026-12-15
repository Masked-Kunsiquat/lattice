package com.lattice.features.journal.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.search.DateRange
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.theme.Spacing
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import org.koin.compose.viewmodel.koinViewModel

/** Screen B, "More filters" (#39): every filter at once; [onShow] hands the draft back to screen A. */
@Composable
fun MoreFiltersScreen(
    onShow: (SearchFilter) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MoreFiltersViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MoreFiltersContent(
        state = state,
        today = viewModel.today(),
        onBack = onBack,
        onEdit = viewModel::edit,
        onClear = viewModel::clear,
        onShow = onShow,
        modifier = modifier,
    )
}

/** The button: "Done" for an empty draft, "No entries match" (disabled) at 0, else "Show N entries". */
internal fun showLabel(draft: SearchFilter, count: Int?, countFailed: Boolean = false): String = when {
    draft.isEmpty -> "Done"
    count == null && countFailed -> "Couldn't count. Show entries"
    count == null -> "Show entries"
    count == 0 -> "No entries match"
    count == 1 -> "Show 1 entry"
    else -> "Show $count entries"
}

private enum class DateChoice { ANY, PRESET, CUSTOM }

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun MoreFiltersContent(
    state: MoreFiltersUiState,
    today: LocalDate,
    onBack: () -> Unit,
    onEdit: ((SearchFilter) -> SearchFilter) -> Unit,
    onClear: () -> Unit,
    onShow: (SearchFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val f = state.draft
    var addingTracker by rememberSaveable { mutableStateOf(false) }
    var pickingDates by rememberSaveable { mutableStateOf(false) }

    SubPageScaffold(
        title = "More filters",
        onBack = onBack,
        modifier = modifier,
        actions = { TextButton(onClick = onClear) { Text("Clear") } },
        bottomBar = {
            Button(
                onClick = { onShow(f) },
                enabled = f.isEmpty || state.count != 0,
                modifier = Modifier.fillMaxWidth().padding(Spacing.screen),
            ) { Text(showLabel(f, state.count, state.countFailed)) }
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.item),
        ) {
            Section("People")
            if (state.people.isEmpty()) EmptyState("No people yet.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                state.people.forEach { p ->
                    FilterChip(selected = f.people.any { it.personId == p.id }, onClick = { onEdit { it.togglePerson(p.id) } }, label = { Text(p.displayName) })
                }
            }
            f.people.forEach { pf ->
                val name = state.people.firstOrNull { it.id == pf.personId }?.displayName ?: "Someone"
                Text(name, style = MaterialTheme.typography.labelLarge)
                val options = listOf(PersonFilter.How.WITH to "With", PersonFilter.How.MENTIONED to "Mentioned", PersonFilter.How.EITHER to "Either")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    options.forEachIndexed { i, (how, label) ->
                        SegmentedButton(
                            selected = pf.how == how,
                            onClick = { onEdit { it.withHow(pf.personId, how) } },
                            shape = SegmentedButtonDefaults.itemShape(i, options.size),
                            // Each person has a row of these: the name says whose it is.
                            modifier = Modifier.testTag("how-${pf.personId}-$how").semantics { contentDescription = "$name: ${label.lowercase()}" },
                        ) { Text(label) }
                    }
                }
            }

            Section("Mood")
            Text("From", style = MaterialTheme.typography.labelLarge)
            MoodFaces(selected = f.mood?.from, label = "From mood", onSelect = { face -> onEdit { it.withMoodEnd(face, it.mood?.to) } })
            Text("To", style = MaterialTheme.typography.labelLarge)
            MoodFaces(selected = f.mood?.to, label = "To mood", onSelect = { face -> onEdit { it.withMoodEnd(it.mood?.from, face) } })
            FilterChip(selected = f.mood == null, onClick = { onEdit { it.withMoodEnd(null, null) } }, label = { Text("Any mood") })

            Section("Trackers")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                f.trackers.forEach { c ->
                    InputChip(
                        selected = true,
                        onClick = { onEdit { it.minusTracker(c.trackerId) } },
                        label = { Text(trackerChipLabel(c, state.trackers.firstOrNull { it.id == c.trackerId })) },
                        trailingIcon = { Text("×") },
                    )
                }
                AssistChip(onClick = { addingTracker = true }, label = { Text("+ Add tracker") })
            }

            // The draft's own too: one no entry uses any more (or a list that failed to load) must still show, to be removed.
            val places = (state.places + f.places.sorted()).distinct()
            val contexts = (state.contexts + f.contexts.sorted()).distinct()
            Section("Places")
            if (places.isEmpty()) EmptyState("No places yet. Add ~place to an entry.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                places.forEach { p -> FilterChip(selected = p in f.places, onClick = { onEdit { it.togglePlace(p) } }, label = { Text("~$p") }) }
            }

            Section("Contexts")
            if (contexts.isEmpty()) EmptyState("No contexts yet. Add +context to an entry.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                contexts.forEach { c -> FilterChip(selected = c in f.contexts, onClick = { onEdit { it.toggleContext(c) } }, label = { Text("+$c") }) }
            }

            Section("Kind")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                listOf(null to "Any", EntryKind.ENTRY to "Entries", EntryKind.CHECKIN to "Check-ins").forEach { (kind, label) ->
                    FilterChip(selected = f.kind == kind, onClick = { onEdit { it.copy(kind = kind) } }, label = { Text(label) })
                }
            }

            Section("Dates")
            val presets = datePresets(today)
            val choice = when {
                f.dates == null -> DateChoice.ANY
                presets.any { it.second == f.dates } -> DateChoice.PRESET
                else -> DateChoice.CUSTOM
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                FilterChip(selected = choice == DateChoice.ANY, onClick = { onEdit { it.copy(dates = null) } }, label = { Text("Any time") })
                presets.forEach { (label, range) ->
                    FilterChip(selected = f.dates == range, onClick = { onEdit { it.copy(dates = range) } }, label = { Text(label) })
                }
                FilterChip(
                    selected = choice == DateChoice.CUSTOM,
                    onClick = { pickingDates = true },
                    label = { Text(if (choice == DateChoice.CUSTOM) dateLabel(f.dates!!, today) else "Custom…") },
                )
            }
        }
    }

    if (addingTracker) {
        TrackerConditionDialog(
            trackers = state.trackers,
            onAdd = { c -> onEdit { it.plusTracker(c) }; addingTracker = false },
            onDismiss = { addingTracker = false },
        )
    }
    if (pickingDates) {
        val picker = rememberDateRangePickerState(
            initialSelectedStartDateMillis = f.dates?.from?.utcMillis(),
            initialSelectedEndDateMillis = f.dates?.to?.utcMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingDates = false },
            confirmButton = {
                TextButton(onClick = {
                    customRange(picker.selectedStartDateMillis, picker.selectedEndDateMillis)?.let { range -> onEdit { it.copy(dates = range) } }
                    pickingDates = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickingDates = false }) { Text("Cancel") } },
        ) { DateRangePicker(state = picker, modifier = Modifier.weight(1f)) }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = Spacing.item))
}

/** The picker's ends (UTC midnights) as an inclusive range, low to high; one end alone is that day; none is null. */
internal fun customRange(startMillis: Long?, endMillis: Long?): DateRange? {
    val a = (startMillis ?: endMillis)?.let(::utcDate) ?: return null
    val b = (endMillis ?: startMillis)?.let(::utcDate) ?: return null
    return DateRange(minOf(a, b), maxOf(a, b))
}

private fun utcDate(ms: Long): LocalDate = Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.UTC).date

private fun LocalDate.utcMillis(): Long = LocalDateTime(this, LocalTime(0, 0)).toInstant(TimeZone.UTC).toEpochMilliseconds()

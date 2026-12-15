package com.lattice.features.journal.search

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.InputChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.search.DateRange
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.components.emoji
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.entry.formatDate
import kotlinx.datetime.LocalDate

/** One active filter as a chip: its label, and the filter without it. */
internal data class FilterChip(val label: String, val without: SearchFilter)

/** Every part of [filter] screen A shows as a chip, in a stable order. The text stays in the box. */
internal fun chipsFor(filter: SearchFilter, people: List<PersonSummary>, trackers: List<TrackerEntity>, today: LocalDate): List<FilterChip> = buildList {
    filter.people.forEach { p ->
        val name = people.firstOrNull { it.id == p.personId }?.displayName ?: "Someone"
        val label = when (p.how) {
            PersonFilter.How.EITHER -> name
            PersonFilter.How.WITH -> "with $name"
            PersonFilter.How.MENTIONED -> "mentioned $name"
        }
        add(FilterChip(label, filter.copy(people = filter.people - p)))
    }
    filter.mood?.let { m ->
        val label = if (m.from == m.to) m.from.emoji() else "${minOf(m.from, m.to).emoji()}–${maxOf(m.from, m.to).emoji()}"
        add(FilterChip(label, filter.copy(mood = null)))
    }
    filter.trackers.forEach { c ->
        add(FilterChip(trackerChipLabel(c, trackers.firstOrNull { it.id == c.trackerId }), filter.minusTracker(c.trackerId)))
    }
    filter.places.sorted().forEach { add(FilterChip("~$it", filter.copy(places = filter.places - it))) }
    filter.contexts.sorted().forEach { add(FilterChip("+$it", filter.copy(contexts = filter.contexts - it))) }
    filter.kind?.let { add(FilterChip(if (it == EntryKind.CHECKIN) "Check-ins" else "Entries", filter.copy(kind = null))) }
    filter.dates?.let { add(FilterChip(dateLabel(it, today), filter.copy(dates = null))) }
}

/** The date presets of the quick picker, each ending today. */
internal fun datePresets(today: LocalDate): List<Pair<String, DateRange>> = listOf(
    "Last 7 days" to DateRange(today.minusDays(6), today),
    "Last 30 days" to DateRange(today.minusDays(29), today),
    "This year" to DateRange(LocalDate(today.year, 1, 1), today),
)

internal fun dateLabel(range: DateRange, today: LocalDate): String =
    datePresets(today).firstOrNull { it.second == range }?.first ?: "${formatDate(range.from)} – ${formatDate(range.to)}"

private fun LocalDate.minusDays(n: Int): LocalDate = LocalDate.fromEpochDays(toEpochDays() - n)

/** Which quick picker is open. */
internal enum class Picker { PERSON, MOOD, PLACE, KIND, DATES }

/** The chip row: each active filter with a ×, then "+ Filter" and "More filters" (screen B). */
@Composable
internal fun SearchChips(
    chips: List<FilterChip>,
    onFilter: (SearchFilter) -> Unit,
    onPick: (Picker) -> Unit,
    onMoreFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
    ) {
        chips.forEach { chip ->
            InputChip(
                selected = true,
                onClick = { onFilter(chip.without) },
                label = { Text(chip.label) },
                // Read as "Remove …", not "times".
                trailingIcon = { Text("×", Modifier.clearAndSetSemantics { }) },
                modifier = Modifier.semantics { onClick(label = "Remove ${chip.label}") { onFilter(chip.without); true } },
            )
        }
        Box {
            AssistChip(onClick = { menu = true }, label = { Text("+ Filter") })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                listOf("Person" to Picker.PERSON, "Mood" to Picker.MOOD, "Place" to Picker.PLACE, "Kind" to Picker.KIND, "Dates" to Picker.DATES)
                    .forEach { (label, picker) -> DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; onPick(picker) }) }
            }
        }
        AssistChip(onClick = onMoreFilters, label = { Text("More filters") })
    }
}

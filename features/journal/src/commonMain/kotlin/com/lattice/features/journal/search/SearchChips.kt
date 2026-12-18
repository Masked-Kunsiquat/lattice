package com.lattice.features.journal.search

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.search.DateRange
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.components.emoji
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.entry.formatDate
import kotlinx.datetime.LocalDate
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.chip_mentioned
import com.lattice.features.journal.resources.chip_someone
import com.lattice.features.journal.resources.chip_with
import com.lattice.features.journal.resources.dates_last_30
import com.lattice.features.journal.resources.dates_last_7
import com.lattice.features.journal.resources.dates_this_year
import com.lattice.features.journal.resources.kind_check_ins
import com.lattice.features.journal.resources.kind_entries
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.journal.resources.chip_add_filter
import com.lattice.features.journal.resources.chip_remove
import com.lattice.features.journal.resources.filter_dates
import com.lattice.features.journal.resources.filter_kind
import com.lattice.features.journal.resources.filter_mood
import com.lattice.features.journal.resources.filter_person
import com.lattice.features.journal.resources.filter_place
import com.lattice.features.journal.resources.more_filters

/** One active filter as a chip: its label, and the filter without it. */
internal data class FilterChip(val label: String, val without: SearchFilter)

/** Every part of [filter] screen A shows as a chip, in a stable order. The text stays in the box. */
@Composable
internal fun chipsFor(filter: SearchFilter, people: List<PersonSummary>, trackers: List<TrackerEntity>, today: LocalDate): List<FilterChip> = buildList {
    filter.people.forEach { p ->
        val name = people.firstOrNull { it.id == p.personId }?.displayName ?: stringResource(Res.string.chip_someone)
        val label = when (p.how) {
            PersonFilter.How.EITHER -> name
            PersonFilter.How.WITH -> stringResource(Res.string.chip_with, name)
            PersonFilter.How.MENTIONED -> stringResource(Res.string.chip_mentioned, name)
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
    filter.kind?.let { add(FilterChip(if (it == EntryKind.CHECKIN) stringResource(Res.string.kind_check_ins) else stringResource(Res.string.kind_entries), filter.copy(kind = null))) }
    filter.dates?.let { add(FilterChip(dateLabel(it, today), filter.copy(dates = null))) }
}

/** The date presets of the quick picker, each ending today. */
@Composable
internal fun datePresets(today: LocalDate): List<Pair<String, DateRange>> = listOf(
    stringResource(Res.string.dates_last_7) to DateRange(today.minusDays(6), today),
    stringResource(Res.string.dates_last_30) to DateRange(today.minusDays(29), today),
    stringResource(Res.string.dates_this_year) to DateRange(LocalDate(today.year, 1, 1), today),
)

@Composable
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
            val remove = stringResource(Res.string.chip_remove, chip.label)
            InputChip(
                selected = true,
                onClick = { onFilter(chip.without) },
                label = { Text(chip.label) },
                // Read as "Remove …", not "times".
                trailingIcon = { Icon(LatticeIcons.Close, contentDescription = null, modifier = Modifier.size(InputChipDefaults.IconSize)) },
                modifier = Modifier.semantics { onClick(label = remove) { onFilter(chip.without); true } },
            )
        }
        Box {
            AssistChip(
                onClick = { menu = true },
                label = { Text(stringResource(Res.string.chip_add_filter)) },
                leadingIcon = { Icon(LatticeIcons.Add, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                listOf(stringResource(Res.string.filter_person) to Picker.PERSON, stringResource(Res.string.filter_mood) to Picker.MOOD, stringResource(Res.string.filter_place) to Picker.PLACE, stringResource(Res.string.filter_kind) to Picker.KIND, stringResource(Res.string.filter_dates) to Picker.DATES)
                    .forEach { (label, picker) -> DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; onPick(picker) }) }
            }
        }
        AssistChip(onClick = onMoreFilters, label = { Text(stringResource(Res.string.more_filters)) })
    }
}

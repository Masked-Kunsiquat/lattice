package com.lattice.features.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.model.PeopleSort
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.reminders.DateItem
import com.lattice.core.data.reminders.DateMath
import com.lattice.core.data.reminders.TodayItem
import com.lattice.core.data.reminders.TouchItem
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.components.FoldButton
import com.lattice.core.ui.components.PersonFace
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.formatShortDate
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.people_add
import com.lattice.features.people.resources.people_all
import com.lattice.features.people.resources.people_archived_count
import com.lattice.features.people.resources.people_clear_search
import com.lattice.features.people.resources.people_no_match
import com.lattice.features.people.resources.people_none
import com.lattice.features.people.resources.people_none_with_label
import com.lattice.features.people.resources.people_row_description
import com.lattice.features.people.resources.people_search_placeholder
import com.lattice.features.people.resources.people_sort
import com.lattice.features.people.resources.people_sort_az
import com.lattice.features.people.resources.people_sort_oldest
import com.lattice.features.people.resources.people_sort_recent
import com.lattice.features.people.resources.people_sort_za
import com.lattice.features.people.resources.people_today_card
import com.lattice.features.people.resources.people_today_card_description
import com.lattice.features.people.resources.people_today_date
import com.lattice.features.people.resources.people_today_in_days
import com.lattice.features.people.resources.people_today_on
import com.lattice.features.people.resources.people_today_touch
import com.lattice.features.people.resources.people_today_when_today
import com.lattice.features.people.resources.today_title
import com.lattice.features.people.today.TodayView
import com.lattice.features.people.today.TodayViewModel
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * The People tab: a search field, label chips, a Today card when reminders are due, and everyone
 * in the chosen order as face rows; archived people sit in a fold (shown plainly while searching).
 */
@Composable
fun PeopleListScreen(
    onOpenPerson: (Long) -> Unit,
    onOpenToday: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PeopleListViewModel = koinViewModel(),
    todayViewModel: TodayViewModel = koinViewModel(),
) {
    LifecycleResumeEffect(viewModel, todayViewModel) {
        viewModel.refreshDay()
        todayViewModel.refreshDay()
        onPauseOrDispose { }
    }
    val today = todayViewModel.state.collectAsStateWithLifecycle().value
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The field's text is held here and set in the same frame as the keystroke: fed back through the
    // flow it would arrive a frame late, and a fast typist's characters could be dropped or reordered.
    // The view model keeps it across a process death, so this starts from the saved search.
    var search by remember { mutableStateOf(viewModel.search.value) }
    val editError by viewModel.editError.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }

    PeopleListContent(
        state = state,
        search = search,
        today = today,
        onSearch = {
            search = it
            viewModel.setSearch(it)
        },
        onLabelFilter = viewModel::setLabelFilter,
        onOpenPerson = onOpenPerson,
        onOpenToday = onOpenToday,
        onAdd = {
            viewModel.clearEditError()
            adding = true
        },
        modifier = modifier,
        onSort = viewModel::setSort,
    )

    if (adding) {
        PersonEditDialog(
            title = stringResource(Res.string.people_add),
            initialName = "",
            initialHandle = "",
            error = editError,
            onChange = viewModel::clearEditError,
            onSave = { name, handle -> viewModel.create(name, handle) { adding = false } },
            onDismiss = { adding = false },
        )
    }
}

/** The list itself, stateless apart from the archived fold, so tests can drive it. */
@Composable
internal fun PeopleListContent(
    state: PeopleListUiState,
    search: String,
    today: TodayView?,
    onSearch: (String) -> Unit,
    onLabelFilter: (Long?) -> Unit,
    onOpenPerson: (Long) -> Unit,
    onOpenToday: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    onSort: (PeopleSort) -> Unit = {},
) {
    var archivedOpen by rememberSaveable { mutableStateOf(false) }
    val items = today?.plan?.items.orEmpty()
    val nothingShown = state.active.isEmpty() && state.archived.isEmpty()

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = { TodayAction(items.size, onOpenToday) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                text = { Text(stringResource(Res.string.people_add)) },
                icon = { Icon(LatticeIcons.Add, contentDescription = null) },
            )
        },
    ) { padding ->
        LazyColumn(
            // The app's outer Scaffold takes no IME inset: without this the last rows stay under the search keyboard.
            modifier = Modifier.padding(padding).fillMaxSize().imePadding(),
            contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, top = Spacing.screen, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.item),
        ) {
            // Nothing until the list loads: an item that showed first (Today's plan can arrive sooner) would
            // stay anchored at the top while the search field and chips were inserted above it, out of view.
            if (!state.loaded) return@LazyColumn
            if (state.anyone) {
                item(key = "search") { SearchAndSort(search, onSearch, state.sort, onSort) }
                if (state.labels.isNotEmpty()) {
                    item(key = "filters") { LabelFilters(state.labels, state.labelFilter, onLabelFilter) }
                }
            }
            if (items.isNotEmpty() && !state.searching) {
                item(key = "today-card") { TodayCard(items, today!!.today, onOpenToday) }
            }
            if (state.loaded && nothingShown) {
                item(key = "empty") {
                    EmptyState(
                        when {
                            !state.anyone -> stringResource(Res.string.people_none)
                            state.searching -> stringResource(Res.string.people_no_match)
                            state.labelFilter != null -> stringResource(Res.string.people_none_with_label)
                            else -> stringResource(Res.string.people_none)
                        },
                    )
                }
            }
            items(state.active, key = { it.id }) { PersonRow(it, state.today, muted = false) { onOpenPerson(it.id) } }
            if (state.archived.isNotEmpty()) {
                val count = state.archived.size
                if (state.searching) {
                    item(key = "archived-header") {
                        Text(
                            pluralStringResource(Res.plurals.people_archived_count, count, count),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(vertical = Spacing.item).testTag("people-archived-heading"),
                        )
                    }
                    items(state.archived, key = { it.id }) { PersonRow(it, state.today, muted = true) { onOpenPerson(it.id) } }
                } else {
                    item(key = "archived-header") {
                        FoldButton(
                            pluralStringResource(Res.plurals.people_archived_count, count, count),
                            open = archivedOpen,
                            onToggle = { archivedOpen = !archivedOpen },
                            modifier = Modifier.padding(vertical = Spacing.item).testTag("people-archived-fold"),
                        )
                    }
                    if (archivedOpen) {
                        items(state.archived, key = { it.id }) { PersonRow(it, state.today, muted = true) { onOpenPerson(it.id) } }
                    }
                }
            }
        }
    }
}

/** The search field with the sort button beside it, shared with the check-in's picker. */
@Composable
internal fun SearchAndSort(search: String, onSearch: (String) -> Unit, sort: PeopleSort, onSort: (PeopleSort) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.tight)) {
        OutlinedTextField(
            value = search,
            onValueChange = onSearch,
            modifier = Modifier.weight(1f).testTag("people-search"),
            singleLine = true,
            placeholder = { Text(stringResource(Res.string.people_search_placeholder)) },
            leadingIcon = { Icon(LatticeIcons.Search, contentDescription = null) },
            trailingIcon = if (search.isNotEmpty()) {
                {
                    IconButton(onClick = { onSearch("") }, modifier = Modifier.testTag("people-search-clear")) {
                        Icon(LatticeIcons.Close, contentDescription = stringResource(Res.string.people_clear_search))
                    }
                }
            } else {
                null
            },
        )
        SortMenu(sort, onSort)
    }
}

@Composable
private fun SortMenu(sort: PeopleSort, onSort: (PeopleSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("people-sort")) {
            Icon(LatticeIcons.Sort, contentDescription = stringResource(Res.string.people_sort, sort.label()))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            PeopleSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label()) },
                    onClick = {
                        open = false
                        onSort(option)
                    },
                    // The row is the control: the radio button only shows which one is on.
                    leadingIcon = { RadioButton(selected = option == sort, onClick = null) },
                    modifier = Modifier.testTag("people-sort-${option.name}").semantics { selected = option == sort },
                )
            }
        }
    }
}

@Composable
private fun PeopleSort.label(): String = stringResource(
    when (this) {
        PeopleSort.RECENT -> Res.string.people_sort_recent
        PeopleSort.OLDEST -> Res.string.people_sort_oldest
        PeopleSort.NAME_AZ -> Res.string.people_sort_az
        PeopleSort.NAME_ZA -> Res.string.people_sort_za
    },
)

/**
 * The "Today" top-bar action. Always shown, so snoozed items stay reachable (and can be unsnoozed)
 * when nothing is due; the count badge appears only when something is due.
 */
@Composable
internal fun TodayAction(count: Int, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onClick, modifier = Modifier.testTag("people-today")) {
            Text(stringResource(Res.string.today_title))
            // Beside the word, not over its last letter (#198).
            if (count > 0) Badge(Modifier.padding(start = Spacing.tight)) { Text(count.toString()) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LabelFilters(labels: List<RelationshipLabel>, selected: Long?, onSelect: (Long?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(Res.string.people_all)) },
            modifier = Modifier.testTag("filter-all"),
        )
        labels.forEach { label ->
            FilterChip(
                selected = selected == label.id,
                onClick = { onSelect(label.id) },
                label = { Text(label.name) },
                modifier = Modifier.testTag("filter-${label.id}"),
            )
        }
    }
}

/** One line for the Today card: each due item as "🎂 Birthday · Sam, in 3 days" or "☎ Stay in touch · Alex". */
@Composable
private fun summaryOf(items: List<TodayItem>, today: LocalDate): String = items.map { item ->
    when (item) {
        is DateItem -> {
            val whenText = when {
                item.daysUntil < 0 -> stringResource(Res.string.people_today_on, formatShortDate(item.on, today))
                item.daysUntil == 0 -> stringResource(Res.string.people_today_when_today)
                else -> pluralStringResource(Res.plurals.people_today_in_days, item.daysUntil, item.daysUntil)
            }
            val icon = if (DateMath.isBirthday(item.label)) "🎂 " else "📅 "
            icon + stringResource(Res.string.people_today_date, item.label.trim(), item.personName, whenText)
        }

        is TouchItem -> "☎ " + stringResource(Res.string.people_today_touch, item.personName)
    }
}.joinToString(" · ")

@Composable
private fun TodayCard(items: List<TodayItem>, today: LocalDate, onClick: () -> Unit) {
    val summary = summaryOf(items, today)
    val description = pluralStringResource(Res.plurals.people_today_card_description, items.size, items.size, summary)
    SectionCard(
        title = null,
        onClick = onClick,
        modifier = Modifier.testTag("people-today-card").clearAndSetSemantics {
            contentDescription = description
            role = Role.Button
            onClick {
                onClick()
                true
            }
        },
    ) {
        Text(pluralStringResource(Res.plurals.people_today_card, items.size, items.size), style = MaterialTheme.typography.titleSmall)
        Text(
            summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * One person as a face row, read as a single button; with [checked] set (the check-in's picker) it
 * is a checkbox instead, on or off.
 */
@Composable
internal fun PersonRow(person: PersonSummary, today: LocalDate, muted: Boolean, checked: Boolean? = null, onClick: () -> Unit) {
    val lastWith = formatLastWith(person.lastWith, today)
    val description = stringResource(Res.string.people_row_description, person.displayName, person.handle, lastWith)
    val nameColor = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("person-row-${person.id}")
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = if (checked == null) Role.Button else Role.Checkbox
                if (checked != null) toggleableState = ToggleableState(checked)
                onClick {
                    onClick()
                    true
                }
            }
            .padding(vertical = Spacing.tight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
    ) {
        PersonFace(person.displayName, personId = person.id, size = 40.dp)
        Column(Modifier.weight(1f)) {
            Text(person.displayName, style = MaterialTheme.typography.titleMedium, color = nameColor)
            Text("@${person.handle}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(lastWith, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (checked != null) Checkbox(checked = checked, onCheckedChange = null)
    }
}

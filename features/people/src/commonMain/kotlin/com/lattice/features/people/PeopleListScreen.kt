package com.lattice.features.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.features.people.today.TodayViewModel
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.people_add
import com.lattice.features.people.resources.people_all
import com.lattice.features.people.resources.people_none
import com.lattice.features.people.resources.people_none_with_label
import com.lattice.features.people.resources.today_title
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.people.resources.people_last_with
import com.lattice.features.people.resources.people_no_check_ins
import com.lattice.features.people.resources.people_archived_count
import org.jetbrains.compose.resources.pluralStringResource

/**
 * The People tab: everyone by last contact, archived people in a collapsed section, and label
 * chips (All plus each label) that narrow the list.
 */
@Composable
fun PeopleListScreen(
    onOpenPerson: (Long) -> Unit,
    onOpenToday: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PeopleListViewModel = koinViewModel(),
    todayViewModel: TodayViewModel = koinViewModel(),
) {
    LifecycleResumeEffect(todayViewModel) {
        todayViewModel.refreshDay()
        onPauseOrDispose { }
    }
    val todayCount = todayViewModel.state.collectAsStateWithLifecycle().value?.items?.size ?: 0
    val state by viewModel.state.collectAsStateWithLifecycle()
    val editError by viewModel.editError.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var archivedOpen by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = { TodayAction(todayCount, onOpenToday) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { viewModel.clearEditError(); adding = true },
                text = { Text(stringResource(Res.string.people_add)) },
                icon = { Icon(LatticeIcons.Add, contentDescription = null) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (state.labels.isNotEmpty()) {
                item(key = "filters") { LabelFilters(state.labels, state.labelFilter, viewModel::setLabelFilter) }
            }
            if (state.loaded && state.active.isEmpty() && state.archived.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        if (state.labelFilter != null) {
                            stringResource(Res.string.people_none_with_label)
                        } else {
                            stringResource(Res.string.people_none)
                        },
                    )
                }
            }
            items(state.active, key = { it.id }) { PersonRow(it) { onOpenPerson(it.id) } }
            if (state.archived.isNotEmpty()) {
                item(key = "archived-header") {
                    Text(
                        (if (archivedOpen) "\u25BE " else "\u25B8 ") + pluralStringResource(Res.plurals.people_archived_count, state.archived.size, state.archived.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable { archivedOpen = !archivedOpen }.padding(vertical = 16.dp),
                    )
                }
                if (archivedOpen) {
                    items(state.archived, key = { it.id }) { PersonRow(it) { onOpenPerson(it.id) } }
                }
            }
        }
    }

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

/**
 * The "Today" top-bar action. Always shown, so snoozed items stay reachable (and can be unsnoozed)
 * when nothing is due; the count badge appears only when something is due.
 */
@Composable
internal fun TodayAction(count: Int, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onClick, modifier = Modifier.testTag("people-today")) {
            if (count > 0) {
                BadgedBox(badge = { Badge { Text(count.toString()) } }) { Text(stringResource(Res.string.today_title)) }
            } else {
                Text(stringResource(Res.string.today_title))
            }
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

@Composable
private fun PersonRow(person: PersonSummary, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(person.displayName, style = MaterialTheme.typography.titleMedium)
        Text("@${person.handle}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            person.lastWith?.let { stringResource(Res.string.people_last_with, formatDate(it)) } ?: stringResource(Res.string.people_no_check_ins),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    }
}

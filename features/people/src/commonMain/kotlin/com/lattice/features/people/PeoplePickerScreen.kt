package com.lattice.features.people

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.model.PeopleSort
import com.lattice.core.ui.components.AddButton
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.components.PinnedSaveBar
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.people_add
import com.lattice.features.people.resources.people_no_match
import com.lattice.features.people.resources.people_none_with_label
import com.lattice.features.people.resources.picker_add_named
import com.lattice.features.people.resources.picker_done
import com.lattice.features.people.resources.picker_done_count
import com.lattice.features.people.resources.picker_none
import com.lattice.features.people.resources.picker_title
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * The check-in's people picker (#199): everyone as the People list shows them, each with a checkbox.
 * [initial] opens ticked; [onDone] gets every ticked id. It writes no contact: the check-in does, on save.
 */
@Composable
internal fun PeoplePickerScreen(
    initial: Set<Long>,
    onDone: (List<Long>) -> Unit,
    onBack: () -> Unit,
    viewModel: PeopleListViewModel = koinViewModel(),
) {
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshDay()
        onPauseOrDispose { }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val editError by viewModel.editError.collectAsStateWithLifecycle()
    // Held here like the People list's, so a fast typist's characters are never dropped.
    var search by remember { mutableStateOf(viewModel.search.value) }
    var ticked by rememberSaveable(stateSaver = listSaver<Set<Long>, Long>({ it.toList() }, { it.toSet() })) { mutableStateOf(initial) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var added by remember { mutableStateOf<Long?>(null) }

    fun setSearch(text: String) {
        search = text
        viewModel.setSearch(text)
    }

    PeoplePickerContent(
        state = state,
        search = search,
        initial = initial,
        ticked = ticked,
        added = added,
        onSearch = ::setSearch,
        onSort = viewModel::setSort,
        onLabelFilter = viewModel::setLabelFilter,
        onToggle = { ticked = if (it in ticked) ticked - it else ticked + it },
        onAdd = {
            viewModel.clearEditError()
            adding = true
        },
        onDone = { onDone(ticked.toList()) },
        onBack = onBack,
    )

    if (adding) {
        // Someone looked for and not found is most likely who to add.
        val name = if (state.searching) searchWords(search).joinToString(" ") else ""
        PersonEditDialog(
            title = stringResource(Res.string.people_add),
            initialName = name,
            initialHandle = suggestHandle(name),
            error = editError,
            onChange = viewModel::clearEditError,
            onSave = { newName, handle ->
                viewModel.create(newName, handle) { id ->
                    adding = false
                    ticked = ticked + id
                    added = id
                    // Nothing may hide the person just added.
                    setSearch("")
                    viewModel.setLabelFilter(null)
                }
            },
            onDismiss = { adding = false },
            handleFollowsName = true,
        )
    }
}

/** The picker itself, stateless, so tests can drive it. [added] is a person just created: the list scrolls to them once. */
@Composable
internal fun PeoplePickerContent(
    state: PeopleListUiState,
    search: String,
    initial: Set<Long>,
    ticked: Set<Long>,
    onSearch: (String) -> Unit,
    onSort: (PeopleSort) -> Unit,
    onLabelFilter: (Long?) -> Unit,
    onToggle: (Long) -> Unit,
    onAdd: () -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
    added: Long? = null,
) {
    // Archived people are offered only if the check-in was already with them, so none is dropped unseen.
    val people = state.active + state.archived.filter { it.id in initial }
    val list = rememberLazyListState()
    var scrolledTo by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(added, people) {
        val at = people.indexOfFirst { it.id == added }
        if (added == null || added == scrolledTo || at < 0) return@LaunchedEffect
        scrolledTo = added
        list.animateScrollToItem(at + if (state.labels.isEmpty()) 1 else 2)
    }
    SubPageScaffold(
        title = stringResource(Res.string.picker_title),
        onBack = onBack,
        modifier = Modifier.imePadding(),
        bottomBar = {
            Column {
                // While searching, the rows need the room; with no match the list offers it by name.
                if (state.loaded && !state.searching) {
                    AddButton(
                        stringResource(Res.string.people_add),
                        onAdd,
                        Modifier.padding(horizontal = Spacing.item).testTag("picker-add"),
                    )
                }
                PinnedSaveBar(
                    saveText = if (ticked.isEmpty()) {
                        stringResource(
                            Res.string.picker_done,
                        )
                    } else {
                        pluralStringResource(Res.plurals.picker_done_count, ticked.size, ticked.size)
                    },
                    enabled = state.loaded,
                    onSave = onDone,
                    saveModifier = Modifier.testTag("picker-done"),
                )
            }
        },
    ) { padding ->
        LazyColumn(
            state = list,
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.item),
            verticalArrangement = Arrangement.spacedBy(Spacing.item),
        ) {
            if (!state.loaded) return@LazyColumn
            if (state.anyone) {
                item(key = "search") { SearchAndSort(search, onSearch, state.sort, onSort) }
                if (state.labels.isNotEmpty()) item(key = "filters") { LabelFilters(state.labels, state.labelFilter, onLabelFilter) }
            }
            if (people.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        stringResource(
                            when {
                                state.anyone && state.searching -> Res.string.people_no_match
                                state.anyone && state.labelFilter != null -> Res.string.people_none_with_label
                                else -> Res.string.picker_none
                            },
                        ),
                    )
                }
                if (state.searching) {
                    item(key = "add-named") {
                        AddButton(
                            stringResource(Res.string.picker_add_named, searchWords(search).joinToString(" ")),
                            onAdd,
                            Modifier.testTag("picker-add-named"),
                        )
                    }
                }
            }
            items(people, key = { it.id }) { person ->
                PersonRow(person, state.today, muted = person.archived, checked = person.id in ticked) { onToggle(person.id) }
            }
        }
    }
}

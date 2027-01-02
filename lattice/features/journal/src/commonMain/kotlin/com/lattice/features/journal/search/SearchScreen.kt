package com.lattice.features.journal.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.search.MeaningProgress
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.data.search.searchedWords
import com.lattice.core.ui.components.PersonSuggestionRows
import com.lattice.core.ui.components.atWord
import com.lattice.features.journal.photos.PhotoSlot
import com.lattice.features.journal.photos.ThumbnailSlot
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.search_failed
import com.lattice.features.journal.resources.search_idle
import com.lattice.features.journal.resources.search_more_failed
import com.lattice.features.journal.resources.search_none
import com.lattice.features.journal.resources.search_none_with_words
import com.lattice.features.journal.resources.search_placeholder
import com.lattice.features.journal.resources.search_related
import com.lattice.features.journal.resources.search_related_getting_ready
import com.lattice.features.journal.resources.search_related_note
import com.lattice.features.journal.timeline.EntryRow
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import shared.ui.components.EmptyState
import shared.ui.components.SubPageScaffold
import shared.ui.theme.Spacing

/** Journal search (#39, screen A): a search box, filter chips and the matching entries. */
@Composable
fun SearchScreen(
    onOpen: (Long) -> Unit,
    onMoreFilters: (SearchFilter) -> Unit,
    moreFiltersResult: String?,
    onMoreFiltersHandled: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Starts from the restored filter's text, so the box shows what is being searched.
    val textState = rememberTextFieldState(initialText = state.filter.text)
    LaunchedEffect(textState) { snapshotFlow { textState.text.toString() }.collect(viewModel::onText) }
    val handedBack by rememberUpdatedState(moreFiltersResult != null)
    LifecycleResumeEffect(viewModel) {
        viewModel.onScreenResumed(filtersHandedBack = handedBack)
        onPauseOrDispose { viewModel.onScreenPaused() }
    }
    // Screen B's filters, handed back through this screen's back-stack entry: applied once, keeping the box text.
    LaunchedEffect(moreFiltersResult) { takeMoreFiltersResult(moreFiltersResult, viewModel::takeHandBack, onMoreFiltersHandled) }
    SearchContent(
        state = state,
        textState = textState,
        today = viewModel.today(),
        onBack = onBack,
        onOpen = onOpen,
        onText = viewModel::onText,
        onFilter = viewModel::setFilter,
        onLoadMore = viewModel::loadMore,
        onMoreFilters = { onMoreFilters(viewModel.filterWithBoxText()) },
        onRetry = viewModel::refresh,
        suggestPeople = viewModel::suggestPeople,
        modifier = modifier,
        focusOnOpen = state.filter.isEmpty,
    )
}

@Composable
internal fun SearchContent(
    state: SearchUiState,
    textState: TextFieldState,
    today: LocalDate,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    onText: (String) -> Unit,
    onFilter: (SearchFilter) -> Unit,
    onLoadMore: () -> Unit,
    onMoreFilters: () -> Unit,
    onRetry: () -> Unit,
    suggestPeople: (String) -> List<PersonSummary>,
    modifier: Modifier = Modifier,
    photo: PhotoSlot = ThumbnailSlot,
    focusOnOpen: Boolean = false,
) {
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    val focus = remember { FocusRequester() }
    FocusOnFirstOpening(focusOnOpen) { focus.requestFocus() }

    val at = atWord(textState)
    val suggestions = at?.let { suggestPeople(it.prefix) }.orEmpty()

    SubPageScaffold(
        title = {
            OutlinedTextField(
                state = textState,
                placeholder = { Text(stringResource(Res.string.search_placeholder)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                inputTransformation = CutToSearchCap,
                modifier = Modifier.fillMaxWidth().padding(end = Spacing.screen).focusRequester(focus).testTag("search-field"),
            )
        },
        onBack = onBack,
        modifier = modifier,
    ) { padding ->
        val list = rememberLazyListState()
        val nearEnd by remember {
            androidx.compose.runtime.derivedStateOf {
                val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                last >= list.layoutInfo.totalItemsCount - 10
            }
        }
        // Not while suggestions replace the rows: nothing is laid out then, so "near the end" would load every page.
        val listing = suggestions.isEmpty()
        // Keyed on the phase too, so a reload that ends with the same rows still lets paging go on; a failed page waits for Try again.
        val ready = state.phase == SearchUiState.Phase.DONE && !state.moreFailed
        LaunchedEffect(nearEnd, listing, ready, state.results.size) {
            if (listing && ready && nearEnd && state.results.isNotEmpty() && !state.endReached) onLoadMore()
        }

        LazyColumn(
            state = list,
            modifier = Modifier.padding(padding).fillMaxSize().imePadding(),
            contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.item),
            verticalArrangement = Arrangement.spacedBy(Spacing.tight),
        ) {
            item(key = "chips") {
                SearchChips(chipsFor(state.filter, state.people, state.trackers, today), onFilter, onPick = { picker = it }, onMoreFilters = onMoreFilters)
            }
            if (suggestions.isNotEmpty()) {
                item(key = "suggestions") {
                    PersonSuggestionRows(suggestions, onPick = { person ->
                        // Bounds from now, not from the last composition: a keystroke may have come in between.
                        val word = atWord(textState) ?: return@PersonSuggestionRows
                        textState.edit { replace(word.start, word.end, "") }
                        // The new text first, so the filter that comes with the chip never holds the @word.
                        onText(textState.text.toString())
                        if (state.filter.people.none { it.personId == person.id }) {
                            onFilter(state.filter.copy(people = state.filter.people + PersonFilter(person.id, PersonFilter.How.EITHER)))
                        }
                    })
                }
            } else {
                when {
                    state.phase == SearchUiState.Phase.IDLE -> item(key = "idle") {
                        EmptyState(stringResource(Res.string.search_idle), Modifier.padding(top = Spacing.screen))
                    }

                    state.failed -> item(key = "failed") {
                        TextButton(onClick = onRetry, modifier = Modifier.padding(top = Spacing.screen)) { Text(stringResource(Res.string.search_failed)) }
                    }

                    state.phase == SearchUiState.Phase.DONE && state.results.isEmpty() ->
                        item(key = "none") { EmptyState(noneText(state.filter), Modifier.padding(top = Spacing.screen)) }

                    else -> {
                        items(state.results, key = { it.item.id }) { r ->
                            // The excerpt is already rendered with names, so the row needs none of its own.
                            EntryRow(r.item, state.zone, photo, onClick = { onOpen(r.item.id) }, names = emptyMap(), datedFrom = today, text = r.text)
                        }
                        if (state.moreFailed) {
                            item(key = "more-failed") {
                                TextButton(onClick = onLoadMore) { Text(stringResource(Res.string.search_more_failed)) }
                            }
                        }
                    }
                }
                if (state.related.isNotEmpty() || state.gettingReady != null) {
                    item(key = "related") { RelatedHeading(state.gettingReady) }
                    items(state.related, key = { "related-${it.item.id}" }) { r ->
                        EntryRow(r.item, state.zone, photo, onClick = { onOpen(r.item.id) }, names = emptyMap(), datedFrom = today, text = r.text)
                    }
                }
            }
        }
    }
    picker?.let { FilterPicker(it, state, today, onFilter, onClose = { picker = null }) }
}

/** Nothing found: with only words to go by, it says so, because related entries may follow (#73). */
@Composable
private fun noneText(filter: SearchFilter): String {
    val words = searchedWords(filter.text)
    return if (words > 0 && filter.copy(text = "").isEmpty) {
        pluralStringResource(Res.plurals.search_none_with_words, words)
    } else {
        stringResource(Res.string.search_none)
    }
}

/** Opens the list of entries close in meaning (#73). [gettingReady]: older entries are still being read for it. */
@Composable
private fun RelatedHeading(gettingReady: MeaningProgress?) {
    Column(Modifier.fillMaxWidth().padding(top = Spacing.item), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
        HorizontalDivider()
        Text(
            stringResource(Res.string.search_related),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = Spacing.item).semantics { heading() },
        )
        Text(
            if (gettingReady == null) {
                stringResource(Res.string.search_related_note)
            } else {
                stringResource(Res.string.search_related_getting_ready, gettingReady.ready, gettingReady.total)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (gettingReady != null) {
            // The line above says it in words.
            LinearProgressIndicator(
                progress = { gettingReady.ready.toFloat() / gettingReady.total },
                modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.tight).clearAndSetSemantics { },
            )
        }
    }
}

/** Screen B's hand-back ([json]): applied if it reads as a filter, and cleared either way, so a bad one never lingers. */
internal fun takeMoreFiltersResult(json: String?, apply: (SearchFilter) -> Unit, clear: () -> Unit) {
    if (json == null) return
    runCatching { Json.decodeFromString<SearchFilter>(json) }.getOrNull()?.let(apply)
    clear()
}

/** Text past [SEARCH_TEXT_CAP] is cut (never half a surrogate pair), so a long paste keeps its start instead of being refused. */
internal val CutToSearchCap = InputTransformation {
    val cut = searchTextCut(asCharSequence())
    if (cut < length) replace(cut, length, "")
}

/**
 * Runs [request] (the box takes focus) once, when the screen first opens with [focusOnOpen]. Coming
 * back to the screen, or a filter emptied later, is not opening: the keyboard stays down.
 */
@Composable
internal fun FocusOnFirstOpening(focusOnOpen: Boolean, request: () -> Unit) {
    val atOpening = rememberSaveable { focusOnOpen }
    var done by rememberSaveable { mutableStateOf(false) }
    if (atOpening && !done) {
        LaunchedEffect(Unit) {
            request()
            done = true
        }
    }
}

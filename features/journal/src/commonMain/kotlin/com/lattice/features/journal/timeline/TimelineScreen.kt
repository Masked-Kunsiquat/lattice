package com.lattice.features.journal.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.platform.NotificationAccess
import com.lattice.core.ui.platform.reducedMotion
import com.lattice.core.ui.text.formatWeekdayDate
import com.lattice.core.ui.text.monthTitle
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.entry.UnknownHandlesSheet
import com.lattice.features.journal.photos.PhotoSlot
import com.lattice.features.journal.photos.ThumbnailSlot
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.timeline_empty
import com.lattice.features.journal.resources.timeline_search
import com.lattice.features.journal.resources.timeline_today
import com.lattice.features.journal.resources.timeline_yesterday
import com.lattice.features.journal.timeline.composer.Composer
import com.lattice.features.journal.timeline.composer.ComposerMoment
import com.lattice.features.journal.timeline.composer.ComposerViewModel
import com.lattice.features.journal.timeline.composer.rememberComposerText
import com.lattice.features.journal.timeline.composer.rememberMomentReady
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * The Journal start screen: a month title and the week strip, the days with today at the bottom, then the
 * composer. A face tap with a blank box starts a check-in ([onFace]); [onOpenEditor] takes the box's text
 * and face to the full editor.
 */
@Composable
fun TimelineScreen(
    onFace: (Face) -> Unit,
    onOpenEditor: (String, Face?) -> Unit,
    onOpen: (Long) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    notifications: NotificationAccess? = null,
    viewModel: TimelineViewModel = koinViewModel(),
    composerViewModel: ComposerViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val today by viewModel.today.collectAsStateWithLifecycle()
    val composer by composerViewModel.state.collectAsStateWithLifecycle()
    // Back after midnight (or a clock change), the strip and "Today" move to the new day.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDay() }
    val box = rememberComposerText(composer, composerViewModel::setText)
    val savedId = composer.newestSaved
    val savedListed = remember(state.days, savedId) { savedId != null && state.days.any { day -> day.items.any { it.id == savedId } } }
    val momentReady = rememberMomentReady(savedId, savedListed)
    TimelineContent(
        state, today, onOpen, onSearch, modifier,
        newestSaved = composer.newestSaved,
        onEntranceShown = composerViewModel::entranceShown,
        moment = {
            // Only once the new row is in the list, so the line never comes before the entry it is about.
            if (momentReady) {
                composer.moment?.let { m ->
                    ComposerMoment(
                        m,
                        notifications,
                        onShown = { composerViewModel.momentShown(m) },
                        onRemindMe = composerViewModel::remindMe,
                        onNotNow = composerViewModel::notNow,
                    )
                }
            }
        },
        composer = {
            Composer(
                composer,
                box,
                onFace = { face -> if (!composerViewModel.tapFace(face)) onFace(face) },
                onSend = { composerViewModel.send(box.text.toString()) },
                onOpen = {
                    composerViewModel.handOff(box.text.toString())?.let { (text, face) -> onOpenEditor(text, face) }
                },
            )
        },
    )
    if (composer.peoplePrompt.pending.isNotEmpty()) {
        UnknownHandlesSheet(
            handles = composer.peoplePrompt.pending.toList(),
            adding = composer.peoplePrompt.adding,
            errors = composer.peoplePrompt.errors,
            onAdd = composerViewModel::addPerson,
            onSkip = composerViewModel::skipPerson,
            onDismiss = composerViewModel::dismissPending,
        )
    }
}

/**
 * The flipped timeline (#129): oldest at the top, today at the bottom, like a chat, so it opens at
 * today with no scroll. The list is reversed, with the data newest first: each day is its rows,
 * newest first, then its heading, so on screen the heading sits above the day's oldest row.
 */
@Composable
internal fun TimelineContent(
    state: TimelineUiState,
    today: LocalDate,
    onOpen: (Long) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    photo: PhotoSlot = ThumbnailSlot,
    /** The composer, pinned under the list. */
    composer: @Composable () -> Unit = {},
    /** The save moment's line and offer, between the list and the composer. */
    moment: @Composable () -> Unit = {},
    /** The row just saved: it animates in and its mood bar grows. */
    newestSaved: Long? = null,
    /** [newestSaved]'s row is in the list and has made its entrance: the view model can stop naming it. */
    onEntranceShown: (Long) -> Unit = {},
) {
    val list = rememberLazyListState()
    val still = reducedMotion()
    val scope = rememberCoroutineScope()
    // The date of each list index, in the order the list emits them.
    val indexDates = remember(state.days) { state.days.flatMap { day -> List(day.items.size + 1) { day.date } } }
    val topDate by remember(indexDates) {
        derivedStateOf { list.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index }?.let { indexDates.getOrNull(it) } }
    }
    // A new newest row (saved while away, the list kept the old one in place) shows when the list
    // was at today: the list holds its first visible row by key, so it would sit just below the screen.
    // [seen] is the newest row last shown, kept across leaving and coming back: a return with nothing
    // new keeps the list's place.
    val newestId = state.days.firstOrNull()?.items?.firstOrNull()?.id
    var seen by rememberSaveable { mutableStateOf<Long?>(null) }
    if (newestId != null && newestId != seen) {
        val seenIndex = seen?.let { id -> rowIndexOf(id, state.days) }
        if (followsNewest(seen, newestId, list.firstVisibleItemIndex, seenIndex)) list.requestScrollToItem(0)
    }
    SideEffect { if (newestId != null) seen = newestId }
    // The row the owner just saved ([newestSaved]) always brings the list to it, even from far back, as a chat
    // does, and wherever it sits (a clock that went back leaves a later entry newest). It is tracked apart from
    // the newest row, because the view model may name it before or after the row reaches the list. The jump
    // is requested while composing, so the list lays out the new data already at that row: its entrance
    // (animateItem, the growing bar) plays on screen instead of after a scroll.
    var handledSaved by rememberSaveable { mutableStateOf<Long?>(null) }
    val savedIndex = if (newestSaved != null && newestSaved != handledSaved) rowIndexOf(newestSaved, state.days) else null
    if (savedIndex != null) list.requestScrollToItem(savedIndex)
    SideEffect { if (savedIndex != null) handledSaved = newestSaved }
    // The saved row is listed: once its entrance is over the view model stops naming it, so it plays once.
    val listed = newestSaved != null && state.days.any { day -> day.items.any { it.id == newestSaved } }
    LaunchedEffect(newestSaved, listed) {
        if (newestSaved != null && listed) {
            if (!still) delay(ENTRANCE_MS)
            onEntranceShown(newestSaved)
        }
    }
    // The composer and the list rise above the keyboard together.
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = Spacing.screen, end = Spacing.tight, top = Spacing.item), verticalAlignment = Alignment.CenterVertically) {
            Text(
                monthTitle(topDate ?: today, today),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).testTag("timeline-title"),
            )
            IconButton(onClick = onSearch) { Icon(LatticeIcons.Search, contentDescription = stringResource(Res.string.timeline_search)) }
        }
        WeekStrip(
            today = today,
            firstDay = state.firstDay,
            marks = state.marks,
            onDay = { date -> listIndexOf(date, state.days)?.let { index -> scope.launch { list.scrollToHeading(index) } } },
            modifier = Modifier.padding(horizontal = Spacing.item),
        )
        LazyColumn(
            state = list,
            reverseLayout = true,
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("timeline-list"),
            contentPadding = PaddingValues(horizontal = Spacing.screen, vertical = Spacing.item),
        ) {
            if (state.loaded && state.days.isEmpty()) {
                item(key = "empty") { EmptyState(stringResource(Res.string.timeline_empty)) }
            }
            state.days.forEach { day ->
                items(day.items, key = { it.id }, contentType = { "row" }) { item ->
                    EntryRow(
                        item,
                        state.zone,
                        photo,
                        onClick = { onOpen(item.id) },
                        names = state.names,
                        modifier = if (still) Modifier else Modifier.animateItem(),
                        barGrows = !still && item.id == newestSaved,
                    )
                }
                item(key = "day-${day.date}", contentType = "heading") {
                    DayHeading(day.date, today, if (still) Modifier else Modifier.animateItem())
                }
            }
        }
        moment()
        composer()
    }
}

/** How long a new row's entrance takes, in ms: its bar grows over [BAR_GROW_MS] after it slides in. */
private const val ENTRANCE_MS = 800L

/**
 * Whether the list should scroll to a new newest row: only when the newest changed from [seen] and
 * the list still showed that row at the bottom. The list holds its first visible row by key, so that
 * row may have moved up to [seenIndex] (two places for a new day's first entry: its row and heading).
 */
internal fun followsNewest(seen: Long?, newest: Long?, firstVisible: Int, seenIndex: Int?): Boolean =
    newest != null && seen != null && newest != seen && seenIndex != null && firstVisible <= seenIndex

/** The list index of the row for entry [id], in the order the list emits [days]: each day's rows, then its heading. */
private fun rowIndexOf(id: Long, days: List<DaySection>): Int? {
    var index = 0
    for (day in days) {
        val at = day.items.indexOfFirst { it.id == id }
        if (at >= 0) return index + at
        index += day.items.size + 1
    }
    return null
}

/**
 * Scrolls so the heading at [index] sits at the top of the list, its day below it. In the reversed
 * list an item's offset runs up from the bottom; near the journal's start the list stops short of
 * putting the heading at the bottom, so the scroll is measured from where it really landed.
 */
private suspend fun LazyListState.scrollToHeading(index: Int) {
    scrollToItem(index)
    val info = layoutInfo
    val heading = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val top = info.viewportEndOffset - info.afterContentPadding
    val rise = top - (heading.offset + heading.size)
    // Scrolling back toward today lifts every row; never past the top.
    if (rise > 0) scrollBy(-rise.toFloat())
}

@Composable
private fun DayHeading(date: LocalDate, today: LocalDate, modifier: Modifier = Modifier) {
    val text = when (date) {
        today -> stringResource(Res.string.timeline_today)
        today.minus(DatePeriod(days = 1)) -> stringResource(Res.string.timeline_yesterday)
        else -> formatWeekdayDate(date, today)
    }
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        // Read in its own case (capitals can be spelled out), and a heading TalkBack can jump between.
        modifier = modifier.fillMaxWidth().padding(top = Spacing.screen, bottom = Spacing.tight).semantics {
            heading()
            contentDescription = text
        },
    )
}

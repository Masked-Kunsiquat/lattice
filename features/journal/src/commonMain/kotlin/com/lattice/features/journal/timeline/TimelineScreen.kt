package com.lattice.features.journal.timeline

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.components.emoji
import com.lattice.features.journal.entry.formatDate
import com.lattice.features.journal.photos.PhotoSlot
import com.lattice.features.journal.photos.ThumbnailSlot
import kotlinx.datetime.LocalDate
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.timeline_empty
import com.lattice.features.journal.resources.timeline_how_are_you
import com.lattice.features.journal.resources.timeline_search
import com.lattice.features.journal.resources.timeline_today
import com.lattice.features.journal.resources.timeline_write
import org.jetbrains.compose.resources.stringResource

/** The Journal start screen: a face row that starts a check-in, then the days, newest first. */
@Composable
fun TimelineScreen(
    onFace: (Face) -> Unit,
    onWrite: () -> Unit,
    onOpen: (Long) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TimelineViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TimelineContent(state, viewModel.today(), onFace, onWrite, onOpen, onSearch, modifier)
}

@Composable
internal fun TimelineContent(
    state: TimelineUiState,
    today: LocalDate,
    onFace: (Face) -> Unit,
    onWrite: () -> Unit,
    onOpen: (Long) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    photo: PhotoSlot = ThumbnailSlot,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onWrite, text = { Text(stringResource(Res.string.timeline_write)) }, icon = { Text("\u270D\uFE0F") })
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "faces") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val searchLabel = stringResource(Res.string.timeline_search)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.timeline_how_are_you), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = onSearch, modifier = Modifier.semantics { contentDescription = searchLabel }) {
                            Text("\uD83D\uDD0D", Modifier.clearAndSetSemantics { })
                        }
                    }
                    MoodFaces(selected = null, onSelect = onFace)
                }
            }
            if (state.loaded && state.days.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        stringResource(Res.string.timeline_empty),
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
            state.days.forEach { day ->
                item(key = "day-${day.date}") { DayHeader(day, today) }
                items(day.items, key = { it.id }) { item ->
                    EntryRow(item, state.zone, photo, onClick = { onOpen(item.id) })
                }
            }
        }
    }
}

@Composable
private fun DayHeader(day: DaySection, today: LocalDate) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            if (day.date == today) stringResource(Res.string.timeline_today) else formatDate(day.date),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        day.averageValence?.let { Text(Face.nearest(it).emoji()) }
    }
}

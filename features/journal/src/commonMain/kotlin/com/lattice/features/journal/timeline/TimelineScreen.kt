package com.lattice.features.journal.timeline

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.mood.Face
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.components.emoji
import com.lattice.features.journal.checkin.formatValue
import com.lattice.features.journal.entry.formatDate
import com.lattice.features.journal.entry.formatTime
import com.lattice.features.journal.photos.PhotoSlot
import com.lattice.features.journal.photos.ThumbnailSlot
import com.lattice.features.journal.photos.TimelinePhotos
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Instant

/** The Journal start screen: a face row that starts a check-in, then the days, newest first. */
@Composable
fun TimelineScreen(
    onFace: (Face) -> Unit,
    onWrite: () -> Unit,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TimelineViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TimelineContent(state, viewModel.today(), onFace, onWrite, onOpen, modifier)
}

@Composable
internal fun TimelineContent(
    state: TimelineUiState,
    today: LocalDate,
    onFace: (Face) -> Unit,
    onWrite: () -> Unit,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
    photo: PhotoSlot = ThumbnailSlot,
) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onWrite, text = { Text("Write") }, icon = { Text("\u270D\uFE0F") })
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "faces") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("How are you?", style = MaterialTheme.typography.titleMedium)
                    MoodFaces(selected = null, onSelect = onFace)
                }
            }
            if (state.loaded && state.days.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Nothing here yet. Tap a face to check in, or write an entry.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
            }
            state.days.forEach { day ->
                item(key = "day-${day.date}") { DayHeader(day, today) }
                items(day.items, key = { it.id }) { item ->
                    ItemRow(item, state, photo, onClick = { onOpen(item.id) })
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
            if (day.date == today) "Today" else formatDate(day.date),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        day.averageValence?.let { Text(Face.nearest(it).emoji()) }
    }
}

@Composable
private fun ItemRow(item: TimelineItem, state: TimelineUiState, photo: PhotoSlot, onClick: () -> Unit) {
    val time = item.occurredAt.toLocalDateTime(state.zone).time
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(formatTime(time.hour, time.minute), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            item.mood?.let { Text(Face.nearest(it.valence).emoji()) }
            if (item.kind == EntryKind.CHECKIN) Text("Check-in", style = MaterialTheme.typography.labelMedium)
        }
        if (item.text.isNotBlank()) {
            Text(item.text, style = MaterialTheme.typography.bodyLarge, maxLines = 4)
        }
        TimelinePhotos(item.photos, photo)
        val extras = buildList {
            item.trackers.forEach { t -> add(buildString { append(t.emoji).append(' ').append(t.tag); t.value?.let { append(' ').append(formatValue(it)) } }) }
            if (item.withPeople.isNotEmpty()) add("with " + item.withPeople.joinToString { it.displayName })
        }
        if (extras.isNotEmpty()) {
            Text(extras.joinToString("  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
    }
}

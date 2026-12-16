package com.lattice.features.journal.timeline

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.mood.Face
import com.lattice.core.data.search.Highlighted
import com.lattice.core.ui.components.emoji
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.checkin.formatValue
import com.lattice.features.journal.entry.formatDate
import com.lattice.features.journal.entry.formatTime
import com.lattice.features.journal.photos.PhotoSlot
import com.lattice.features.journal.photos.TimelinePhotos
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.entry_kind_check_in
import org.jetbrains.compose.resources.stringResource

/**
 * One entry or check-in in a list: the timeline's row, shared with search. [showDate] adds the
 * date before the time (search has no day headers); [text] replaces the entry's text with an
 * excerpt whose [Highlighted.ranges] are marked.
 */
@Composable
internal fun EntryRow(
    item: TimelineItem,
    zone: TimeZone,
    photo: PhotoSlot,
    onClick: () -> Unit,
    showDate: Boolean = false,
    text: Highlighted? = null,
) {
    val time = item.occurredAt.toLocalDateTime(zone)
    val clock = formatTime(time.hour, time.minute)
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Spacing.item),
        verticalArrangement = Arrangement.spacedBy(Spacing.tight),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item), verticalAlignment = Alignment.CenterVertically) {
            Text(
                // The entry's stored day, as the timeline groups and date filters use it, not the viewing zone's.
                if (showDate) "${formatDate(item.localDate)} · $clock" else clock,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            item.mood?.let { Text(Face.nearest(it.valence).emoji()) }
            if (item.kind == EntryKind.CHECKIN) Text(stringResource(Res.string.entry_kind_check_in), style = MaterialTheme.typography.labelMedium)
        }
        if (text != null) {
            // No line limit: the excerpt is already short, and a limit could hide its only match.
            if (text.text.isNotBlank()) Text(marked(text), style = MaterialTheme.typography.bodyLarge)
        } else if (item.text.isNotBlank()) {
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
        HorizontalDivider(modifier = Modifier.padding(top = Spacing.tight))
    }
}

@Composable
private fun marked(h: Highlighted): AnnotatedString {
    val style = SpanStyle(fontWeight = FontWeight.Bold, background = MaterialTheme.colorScheme.primaryContainer)
    return buildAnnotatedString {
        append(h.text)
        h.ranges.forEach { addStyle(style, it.first, it.last + 1) }
    }
}

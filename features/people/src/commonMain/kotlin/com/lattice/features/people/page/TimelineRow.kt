package com.lattice.features.people.page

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.mood.Face
import com.lattice.core.data.tokens.renderTokens
import com.lattice.core.ui.components.face.MoodFace
import com.lattice.core.ui.components.label
import com.lattice.core.ui.text.formatWeekdayDate
import com.lattice.core.ui.text.tokenText
import kotlinx.datetime.LocalDate

/** An entry in the With them or Mentioned list: its date and mood, then up to three lines of text, shown as the timeline shows it ([names]: handle to name). */
@Composable
internal fun TimelineRow(item: TimelineItem, today: LocalDate, names: Map<String, String>, onClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(formatWeekdayDate(item.localDate, today), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            item.mood?.let {
                val face = Face.nearest(it.valence)
                val name = face.label()
                MoodFace(face, MOOD_FACE, Modifier.semantics { contentDescription = name })
            }
        }
        if (item.text.isNotBlank()) {
            val shown = remember(item.text, names) { renderTokens(item.text, names) }
            Text(tokenText(shown), style = MaterialTheme.typography.bodyLarge, maxLines = 3)
        }
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
    }
}

/** The entry's mood beside its date. */
private val MOOD_FACE = 18.dp

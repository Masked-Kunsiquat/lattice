package com.lattice.features.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.components.label
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.insights.resources.Res
import com.lattice.features.insights.resources.insights_calendar
import com.lattice.features.insights.resources.insights_calendar_described
import com.lattice.features.insights.resources.insights_calendar_described_empty
import com.lattice.features.insights.resources.insights_face_count
import com.lattice.features.insights.resources.insights_month_initials
import com.lattice.features.insights.resources.insights_next_year
import com.lattice.features.insights.resources.insights_no_checkin
import com.lattice.features.insights.resources.insights_previous_year
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

private val CELL_HEIGHT = 11.dp
private val CELL_GAP = 2.dp

/** [year]'s days in order, up to and including [through]: later days are not drawn (they are not missed check-ins). */
internal fun calendarDays(year: Int, through: LocalDate): List<LocalDate> =
    generateSequence(LocalDate(year, 1, 1)) { it.plus(DatePeriod(days = 1)) }
        .takeWhile { it.year == year && it <= through }
        .toList()

/**
 * "Mood by day" (#58): one calendar [year], a column per month and a cell per day, each its face's
 * colour or "No check-in". The arrows run over [years]; the span picker does not apply here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MoodCalendar(year: Int, years: IntRange, calendar: Map<LocalDate, Face>, today: LocalDate, onYear: (Int) -> Unit) {
    val colors = LocalMoodColors.current
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.item)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.insights_calendar),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            val previous = stringResource(Res.string.insights_previous_year)
            val next = stringResource(Res.string.insights_next_year)
            TextButton(onClick = { onYear(year - 1) }, enabled = year > years.first, modifier = Modifier.semantics { contentDescription = previous }) {
                Text("‹", style = MaterialTheme.typography.titleLarge)
            }
            Text("$year", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { onYear(year + 1) }, enabled = year < years.last, modifier = Modifier.semantics { contentDescription = next }) {
                Text("›", style = MaterialTheme.typography.titleLarge)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            for (initial in stringArrayResource(Res.array.insights_month_initials)) {
                Text(
                    initial,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // TalkBack hears the year's days by face, best first ("Good 20, Meh 12"), not 365 cells.
        val counts = Face.entries.reversed().mapNotNull { face ->
            val n = calendar.count { it.key.year == year && it.value == face }
            if (n == 0) null else stringResource(Res.string.insights_face_count, face.label(), n)
        }
        val described = if (counts.isEmpty()) {
            stringResource(Res.string.insights_calendar_described_empty, year)
        } else {
            stringResource(Res.string.insights_calendar_described, year, counts.joinToString(", "))
        }
        Canvas(Modifier.fillMaxWidth().height((CELL_HEIGHT + CELL_GAP) * 31).semantics { contentDescription = described }) {
            val column = size.width / 12
            val gap = CELL_GAP.toPx()
            val height = CELL_HEIGHT.toPx()
            for (date in calendarDays(year, today)) {
                val color = calendar[date]?.let(colors::of) ?: colors.none
                drawRoundRect(
                    color,
                    topLeft = Offset(date.month.ordinal * column + gap / 2, (date.day - 1) * (height + gap)),
                    size = Size(column - gap, height),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item + Spacing.tight), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
            for (face in Face.entries) LegendItem(colors.of(face), face.label())
            LegendItem(colors.none, stringResource(Res.string.insights_no_checkin))
        }
    }
}

@Composable
private fun LegendItem(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.tight)) {
        Box(Modifier.size(12.dp).background(color, RoundedCornerShape(2.dp)))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

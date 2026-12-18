package com.lattice.features.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.lattice.core.data.insights.InsightRow
import com.lattice.core.data.insights.InsightRows
import com.lattice.core.data.insights.Metric
import com.lattice.core.data.insights.RowSubject
import com.lattice.core.ui.text.signedFigures
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.insights.resources.Res
import com.lattice.features.insights.resources.insights_by_weekday
import com.lattice.features.insights.resources.insights_estimate_energy
import com.lattice.features.insights.resources.insights_estimate_mood
import com.lattice.features.insights.resources.insights_weekday_described
import com.lattice.features.insights.resources.insights_weekday_initials
import com.lattice.features.insights.resources.insights_weekday_thin
import com.lattice.features.insights.resources.insights_weekday_unclear
import com.lattice.features.insights.resources.insights_weekdays
import kotlinx.datetime.DayOfWeek
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

/** What one weekday's test found: a difference that holds up, one that does not, or too few days. */
internal sealed interface WeekdayResult {
    data class Holds(val row: InsightRow, val better: Boolean) : WeekdayResult
    data object Unclear : WeekdayResult
    data object Thin : WeekdayResult
}

internal data class WeekdayCell(val day: DayOfWeek, val result: WeekdayResult)

/** The seven weekdays, Monday first, from the view's rows (a day with no row was not tested: too few days). */
internal fun weekdayCells(rows: InsightRows): List<WeekdayCell> {
    fun InsightRow.weekday() = (subject as? RowSubject.Weekday)?.day
    return DayOfWeek.entries.map { day ->
        val result = rows.better.firstOrNull { it.weekday() == day }?.let { WeekdayResult.Holds(it, better = true) }
            ?: rows.worse.firstOrNull { it.weekday() == day }?.let { WeekdayResult.Holds(it, better = false) }
            ?: if (rows.unclear.any { it.weekday() == day }) WeekdayResult.Unclear else WeekdayResult.Thin
        WeekdayCell(day, result)
    }
}

/** True for a tracker's row: weekdays are shown in the strip, not among the rows and lists. */
internal fun RowSubject.isTracker(): Boolean = this is RowSubject.Tracker

/**
 * "By day of the week": one line of seven cells. A day that holds up shows its difference, tinted
 * like the range bars; any other day shows a quiet dot. Not tappable (search has no weekday filter).
 */
@Composable
internal fun WeekdayStrip(rows: InsightRows, metric: Metric) {
    val colors = LocalMoodColors.current
    val initials = stringArrayResource(Res.array.insights_weekday_initials)
    val names = stringArrayResource(Res.array.insights_weekdays)
    val estimate = if (metric == Metric.MOOD) Res.string.insights_estimate_mood else Res.string.insights_estimate_energy
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.item)) {
        Text(stringResource(Res.string.insights_by_weekday), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Row(Modifier.fillMaxWidth()) {
            for (cell in weekdayCells(rows)) {
                val result = cell.result
                val figures = (result as? WeekdayResult.Holds)?.row?.let { signedFigures(it.estimate, it.low, it.high) }.orEmpty()
                val said = when (result) {
                    is WeekdayResult.Holds -> stringResource(estimate, figures[0], figures[1], figures[2])
                    WeekdayResult.Unclear -> stringResource(Res.string.insights_weekday_unclear)
                    WeekdayResult.Thin -> stringResource(Res.string.insights_weekday_thin)
                }
                val described = stringResource(Res.string.insights_weekday_described, names[cell.day.ordinal], said)
                Column(
                    Modifier.weight(1f).clearAndSetSemantics { contentDescription = described },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.tight),
                ) {
                    Text(initials[cell.day.ordinal], style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (result is WeekdayResult.Holds) {
                        Text(
                            figures[0],
                            maxLines = 1,
                            softWrap = false,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (result.better) colors.goodInk else colors.bad,
                        )
                    } else {
                        Text("·", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

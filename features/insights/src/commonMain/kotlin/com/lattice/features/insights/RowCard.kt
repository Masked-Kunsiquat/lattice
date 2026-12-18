package com.lattice.features.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.data.insights.InsightRow
import com.lattice.core.data.insights.Metric
import com.lattice.core.ui.text.signedFigures
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.insights.resources.Res
import com.lattice.features.insights.resources.insights_estimate_energy
import com.lattice.features.insights.resources.insights_estimate_mood
import com.lattice.features.insights.resources.insights_read_these_days
import com.lattice.features.insights.resources.insights_row_days
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * One row in style A: label, "about +0.6 of a face (likely +0.3 to +0.9)", the range bar, and the
 * day counts. [onClick] null (a weekday) leaves the card untappable; it still reads as one unit.
 */
@Composable
internal fun RowCard(row: InsightRow, metric: Metric, barColor: Color, onClick: (() -> Unit)?) {
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(Spacing.screen, Spacing.item + Spacing.tight), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
            Text(row.subject.label(), style = MaterialTheme.typography.bodyLarge)
            val estimate = if (metric == Metric.MOOD) Res.string.insights_estimate_mood else Res.string.insights_estimate_energy
            val (shown, low, high) = signedFigures(row.estimate, row.low, row.high)
            Text(
                stringResource(estimate, shown, low, high),
                style = MaterialTheme.typography.bodyMedium,
            )
            RangeBar(row, barColor)
            Text(
                pluralStringResource(Res.plurals.insights_row_days, row.withDays, row.withDays, row.withoutDays),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (onClick != null) {
        val readThem = stringResource(Res.string.insights_read_these_days)
        Card(modifier = Modifier.fillMaxWidth().clickable(onClickLabel = readThem, onClick = onClick)) { content() }
    } else {
        Card(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) { content() }
    }
}

/** The 95% range over ±1.5 units, a tick at zero, and a dot at the estimate. Decorative: the text above says it. */
@Composable
private fun RangeBar(row: InsightRow, color: Color) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val tick = MaterialTheme.colorScheme.outline
    val dot = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val mid = size.height / 2
        drawRect(track, topLeft = Offset(0f, mid - 1.dp.toPx()), size = Size(size.width, 2.dp.toPx()))
        drawRect(tick, topLeft = Offset(size.width / 2, 0f), size = Size(1.dp.toPx(), size.height))
        val left = rangeFraction(row.low) * size.width
        val right = rangeFraction(row.high) * size.width
        val barHeight = 6.dp.toPx()
        drawRoundRect(
            color,
            topLeft = Offset(left, mid - barHeight / 2),
            size = Size((right - left).coerceAtLeast(barHeight), barHeight),
            cornerRadius = CornerRadius(barHeight / 2),
        )
        drawCircle(dot, radius = 5.dp.toPx(), center = Offset(rangeFraction(row.estimate) * size.width, mid))
    }
}

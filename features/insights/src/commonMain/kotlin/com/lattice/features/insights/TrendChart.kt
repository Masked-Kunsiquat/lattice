package com.lattice.features.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.data.insights.Span
import com.lattice.core.data.insights.TrendPoint
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.components.label
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.insights.resources.Res
import com.lattice.features.insights.resources.insights_months
import com.lattice.features.insights.resources.insights_trend_described
import com.lattice.features.insights.resources.insights_trend_described_latest
import com.lattice.features.insights.resources.insights_trend_month
import com.lattice.features.insights.resources.insights_trend_week
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

private val CHART_HEIGHT = 150.dp

/**
 * The trend (#58): average mood by week (90 days) or by month, with a band over the middle half of
 * each period's days. A period with no mood leaves a gap in both. Always mood: energy has no trend.
 */
@Composable
internal fun TrendChart(span: Span, points: List<TrendPoint>) {
    val title = stringResource(if (span == Span.D90) Res.string.insights_trend_week else Res.string.insights_trend_month)
    // TalkBack also hears where the line ends ("Latest: Good").
    val latest = points.lastOrNull { it.mean != null }?.mean?.let { Face.nearest(it).label() }
    val described = if (latest == null) {
        stringResource(Res.string.insights_trend_described, title)
    } else {
        stringResource(Res.string.insights_trend_described_latest, title, latest)
    }
    val months = stringArrayResource(Res.array.insights_months)
    fun dateLabel(d: LocalDate): String = if (span == Span.D90) "${months[d.month.ordinal]} ${d.day}" else "${months[d.month.ordinal]} ${d.year}"
    val line = LocalMoodColors.current.goodInk
    val grid = MaterialTheme.colorScheme.outlineVariant
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.item)) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Row(Modifier.fillMaxWidth().height(CHART_HEIGHT), horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
            Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                for (face in Face.entries.reversed()) {
                    Text(face.label(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Canvas(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = described }) {
                // Valence −1..1 runs bottom to top; the gridlines sit on the five faces, matching the labels.
                val pad = 8.dp.toPx()
                val h = size.height - 2 * pad
                fun y(v: Double) = pad + ((1 - v) / 2 * h).toFloat()
                fun x(i: Int) = if (points.size <= 1) size.width / 2 else i * size.width / (points.size - 1)
                for (face in Face.entries) drawLine(grid, Offset(0f, y(face.valence)), Offset(size.width, y(face.valence)))
                // Each run of periods with a mood is drawn on its own, so a gap breaks the band and the line.
                val runs = mutableListOf<MutableList<Int>>()
                points.forEachIndexed { i, p ->
                    if (p.mean == null) return@forEachIndexed
                    if (runs.isEmpty() || runs.last().last() != i - 1) runs += mutableListOf(i) else runs.last() += i
                }
                for (run in runs) {
                    if (run.size == 1) {
                        // A lone period (empty neighbours) still shows its middle half: a short upright band.
                        val i = run.single()
                        val p = points[i]
                        val half = 4.dp.toPx()
                        val top = y(p.p75!!)
                        drawRoundRect(
                            line.copy(alpha = 0.2f),
                            topLeft = Offset(x(i) - half, top),
                            size = Size(2 * half, y(p.p25!!) - top),
                            cornerRadius = CornerRadius(half),
                        )
                        drawCircle(line, radius = 3.dp.toPx(), center = Offset(x(i), y(p.mean!!)))
                        continue
                    }
                    val band = Path().apply {
                        run.forEachIndexed { k, i -> if (k == 0) moveTo(x(i), y(points[i].p75!!)) else lineTo(x(i), y(points[i].p75!!)) }
                        run.reversed().forEach { i -> lineTo(x(i), y(points[i].p25!!)) }
                        close()
                    }
                    drawPath(band, line.copy(alpha = 0.2f))
                    val path = Path().apply {
                        run.forEachIndexed { k, i -> if (k == 0) moveTo(x(i), y(points[i].mean!!)) else lineTo(x(i), y(points[i].mean!!)) }
                    }
                    drawPath(path, line, style = Stroke(width = 2.5.dp.toPx(), join = StrokeJoin.Round))
                }
            }
        }
        if (points.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(dateLabel(points.first().start), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(dateLabel(points.last().start), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

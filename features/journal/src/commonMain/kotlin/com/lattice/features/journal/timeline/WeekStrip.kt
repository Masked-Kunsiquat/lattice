package com.lattice.features.journal.timeline

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.components.face.MoodFace
import com.lattice.core.ui.components.label
import com.lattice.core.ui.text.formatWeekdayDate
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.timeline_strip_has_entries
import com.lattice.features.journal.resources.timeline_strip_range
import com.lattice.features.journal.resources.timeline_strip_today
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/**
 * The timeline's week strip (#129): 7 days ending today, each with its weekday letter, its mark
 * ([marks]: a face ringed with one arc per mood, or a dot; nothing for a day without entries) and its date, today highlighted.
 * It swipes a week at a time back to [firstDay]'s week and never past today; a tap calls [onDay].
 */
@Composable
internal fun WeekStrip(
    today: LocalDate,
    firstDay: LocalDate?,
    marks: Map<LocalDate, DayMark>,
    onDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pages = weekCount(firstDay, today)
    val pager = rememberPagerState(pageCount = { pages })
    // Reversed: page 0 (this week) sits at the right, and older weeks come in from the left.
    HorizontalPager(pager, modifier.fillMaxWidth().testTag("week-strip"), reverseLayout = true, key = { it }) { page ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.tight)) {
            weekOf(page, today).forEach { date ->
                StripDay(date, marks[date], date == today, { onDay(date) }, today, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StripDay(date: LocalDate, mark: DayMark?, isToday: Boolean, onClick: () -> Unit, today: LocalDate, modifier: Modifier) {
    val hasEntries = stringResource(Res.string.timeline_strip_has_entries)
    val todayWord = stringResource(Res.string.timeline_strip_today)
    val face = (mark as? DayMark.Mood)?.face?.label()
    // A day whose moods differ also says how far it swung, lowest to highest.
    val range = (mark as? DayMark.Mood)?.slices?.distinct()?.takeIf { it.size > 1 }?.sortedBy { it.valence }?.let { faces ->
        stringResource(Res.string.timeline_strip_range, faces.first().label(), faces.last().label())
    }
    val spoken = buildString {
        append(formatWeekdayDate(date, today))
        when (mark) {
            is DayMark.Mood -> {
                append(", ").append(face)
                if (range != null) append(", ").append(range)
            }

            DayMark.Plain -> append(", ").append(hasEntries)

            null -> Unit
        }
        if (isToday) append(", ").append(todayWord)
    }
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(if (isToday) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics { contentDescription = spoken }
            .testTag("strip-day-$date")
            .padding(vertical = Spacing.tight),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text(formatWeekdayDate(date, today).take(1), style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.clearAndSetSemantics {})
        Box(Modifier.height(MARK_HEIGHT), contentAlignment = Alignment.Center) {
            when (mark) {
                // Ringed in its mood colours, one arc per mood in logged order, as the rows' bars are coloured.
                is DayMark.Mood -> {
                    val moodColors = LocalMoodColors.current
                    val colours = mark.slices.map { moodColors.of(it) }
                    Box(Modifier.size(MARK_HEIGHT), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.matchParentSize()) { drawRing(colours, RING.toPx()) }
                        // The day's words are on the column; the face is decoration.
                        MoodFace(mark.face, FACE_SIZE)
                    }
                }

                DayMark.Plain -> Box(Modifier.size(DOT).clip(CircleShape).background(muted))

                null -> Unit
            }
        }
        Text(date.day.toString(), style = MaterialTheme.typography.labelMedium, modifier = Modifier.clearAndSetSemantics {})
    }
}

/** Room for a face, so a day with one is as tall as a day without. */
private val MARK_HEIGHT = 28.dp

/** A day's face inside its ring: small, but its eyes and mouth still show. */
private val FACE_SIZE = 18.dp

/** The mood-colour ring around a day's face. */
private val RING = 2.dp

/** A day with entries but no mood. */
private val DOT = 6.dp

/** Draws [colours] as the arcs [ringArcs] gives, inside the box. */
private fun DrawScope.drawRing(colours: List<Color>, stroke: Float) {
    val inset = stroke / 2
    val box = Size(size.width - stroke, size.height - stroke)
    ringArcs(colours.size).forEachIndexed { i, (start, sweep) ->
        drawArc(
            color = colours[i],
            startAngle = start,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = box,
            style = Stroke(stroke),
        )
    }
}

/**
 * The ring's arcs for [n] moods as (start, sweep) in degrees, clockwise from 12 o'clock (-90; angles
 * run clockwise from 3 o'clock). Each gets an equal share, less [GAP_DEGREES] centred on its edges
 * while there are 2 to [MAX_GAPPED]; one mood is a whole ring, more than [MAX_GAPPED] touch.
 */
internal fun ringArcs(n: Int): List<Pair<Float, Float>> {
    if (n <= 0) return emptyList()
    val sweep = 360f / n
    val gap = if (n in 2..MAX_GAPPED) GAP_DEGREES else 0f
    return List(n) { i -> (-90f + i * sweep + gap / 2) to (sweep - gap) }
}

/** The space between two arcs of a day's ring. */
private const val GAP_DEGREES = 6f

/** Past this many moods the ring has no gaps, so thin arcs do not vanish. */
private const val MAX_GAPPED = 8

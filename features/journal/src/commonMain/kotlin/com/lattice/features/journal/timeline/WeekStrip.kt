package com.lattice.features.journal.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.components.emoji
import com.lattice.core.ui.components.label
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.timeline_strip_has_entries
import com.lattice.features.journal.resources.timeline_strip_today
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/**
 * The timeline's week strip (#129): 7 days ending today, each with its weekday letter, its mark
 * ([marks]: a face ringed in its mood colour, or a dot; nothing for a day without entries) and its date, today highlighted.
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
    val spoken = buildString {
        append(headingDate(date, today))
        when (mark) {
            is DayMark.Mood -> append(", ").append(face)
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
        Text(headingDate(date, today).take(1), style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.clearAndSetSemantics {})
        Box(Modifier.height(MARK_HEIGHT), contentAlignment = Alignment.Center) {
            when (mark) {
                // Ringed in its mood colour, as the rows' bars are, so the colours can be learned here.
                is DayMark.Mood -> Box(
                    Modifier.size(MARK_HEIGHT).border(RING, LocalMoodColors.current.of(mark.face), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(mark.face.emoji(), modifier = Modifier.clearAndSetSemantics {})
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

/** The mood-colour ring around a day's face. */
private val RING = 2.dp

/** A day with entries but no mood. */
private val DOT = 6.dp

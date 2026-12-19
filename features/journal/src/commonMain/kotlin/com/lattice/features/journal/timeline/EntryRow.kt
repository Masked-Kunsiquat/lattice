package com.lattice.features.journal.timeline

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.EventSource
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.mood.Face
import com.lattice.core.data.search.Highlighted
import com.lattice.core.data.tokens.RenderedToken
import com.lattice.core.data.tokens.TokenKind
import com.lattice.core.data.tokens.renderTokens
import com.lattice.core.data.tokens.spaced
import com.lattice.core.ui.components.TagChip
import com.lattice.core.ui.components.label
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.Spacing
import com.lattice.core.ui.theme.tokenColor
import com.lattice.features.journal.checkin.formatValue
import com.lattice.features.journal.entry.formatDate
import com.lattice.features.journal.entry.formatTime
import com.lattice.features.journal.photos.PhotoSlot
import com.lattice.features.journal.photos.TimelinePhotos
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * One entry or check-in in a list: the timeline's row, shared with search (#129). A bar in its
 * mood's colour on the leading edge (none without a mood), the time, the text with its tokens
 * shown as names in their own colours ([names]: handle to name), the photos, then chips for a
 * check-in's tapped trackers and "with" people. [showDate] adds the date before the time (search has no
 * day headers); [text] replaces the entry's text with an already rendered excerpt whose
 * [Highlighted.ranges] are marked. [barGrows] draws the bar growing in once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EntryRow(
    item: TimelineItem,
    zone: TimeZone,
    photo: PhotoSlot,
    onClick: () -> Unit,
    names: Map<String, String>,
    showDate: Boolean = false,
    text: Highlighted? = null,
    modifier: Modifier = Modifier,
    /** The bar grows to its full height once (a row just saved); the caller leaves it off under reduced motion. */
    barGrows: Boolean = false,
) {
    val time = item.occurredAt.toLocalDateTime(zone)
    val clock = formatTime(time.hour, time.minute)
    val colors = TokenKind.entries.associateWith { tokenColor(it) }
    // Only a row that is growing in has an animation at all (search rows and old rows never do).
    val grown = if (barGrows) remember { Animatable(0f) } else null
    if (grown != null) LaunchedEffect(Unit) { grown.animateTo(1f, tween(BAR_GROW_MS)) }
    Box(modifier.fillMaxWidth().clickable(onClick = onClick)) {
        item.mood?.let { mood ->
            val face = Face.nearest(mood.valence)
            val bar = LocalMoodColors.current.of(face)
            val spoken = face.label()
            Box(
                // Colour alone shows nothing to TalkBack: the bar reads as its face's name.
                Modifier.matchParentSize().padding(vertical = Spacing.item).testTag("mood-bar").semantics { contentDescription = spoken }.drawBehind {
                    val w = BAR_WIDTH.toPx()
                    // On the start edge, where the text leaves room: the right in a right-to-left layout.
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f
                    // Growing in from the middle, so the bar opens both ways.
                    val h = size.height * (grown?.value ?: 1f)
                    drawRoundRect(bar, topLeft = Offset(x, (size.height - h) / 2), size = Size(w, h), cornerRadius = CornerRadius(w / 2))
                },
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = BAR_WIDTH + Spacing.item, top = Spacing.item, bottom = Spacing.item),
            verticalArrangement = Arrangement.spacedBy(Spacing.tight),
        ) {
            Text(
                // The entry's stored day, as the timeline groups and date filters use it, not the viewing zone's.
                if (showDate) "${formatDate(item.localDate)} · $clock" else clock,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (text != null) {
                // No line limit: the excerpt is already short, and a limit could hide its only match.
                if (text.text.isNotBlank()) Text(styled(text.text, text.tokens, colors, text.ranges), style = MaterialTheme.typography.bodyLarge)
            } else if (item.text.isNotBlank()) {
                val rendered = remember(item.text, names) { renderTokens(item.text, names) }
                Text(styled(rendered.text, rendered.tokens, colors, emptyList()), style = MaterialTheme.typography.bodyLarge, maxLines = 4)
            }
            TimelinePhotos(item.photos, photo)
            // A tracker written in the text already shows there: only tapped ones become chips. A tap and a
            // written token for the same tracker are two events (the tap carries its own amount), so both show.
            val tapped = item.trackers.filter { it.source == EventSource.TAP }
            if (tapped.isNotEmpty() || item.withPeople.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.tight), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                    tapped.forEach { t ->
                        TagChip(buildString { append(t.emoji).append(' ').append(spaced(t.tag)); t.value?.let { append(' ').append(formatValue(it)) } })
                    }
                    item.withPeople.forEach { TagChip(it.displayName) }
                }
            }
        }
    }
}

/** The bar's width: thin, so it reads as colour, not as a control. */
private val BAR_WIDTH = 4.dp

private const val BAR_GROW_MS = 350

@Composable
private fun styled(text: String, tokens: List<RenderedToken>, colors: Map<TokenKind, Color>, marks: List<IntRange>): AnnotatedString {
    // A match takes the colour made for its background, over a token's colour too (amber on amber is unreadable).
    val mark = SpanStyle(
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        fontWeight = FontWeight.Bold,
        background = MaterialTheme.colorScheme.primaryContainer,
    )
    return buildAnnotatedString {
        append(text)
        tokens.forEach { addStyle(SpanStyle(color = colors.getValue(it.kind)), it.range.first, it.range.last + 1) }
        marks.forEach { addStyle(mark, it.first, it.last + 1) }
    }
}

package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.theme.Spacing

/** Which part of a card drawn as separate lazy items one item is: only [Top] and [Bottom] are rounded and closed. */
enum class CardEdge { Top, Middle, Bottom }

/**
 * Draws this item as one part of a card ([SectionCard]'s colour, border and corner), so a list's
 * rows can be lazy items, keyed and draggable, and still read as one card (#170): a [CardTop], the
 * rows each with `cardPart(CardEdge.Middle)`, then a [CardBottom]. Each part paints a rounded
 * rectangle stretched past its open edges and clipped to itself, so stacked parts join seamlessly.
 */
fun Modifier.cardPart(edge: CardEdge): Modifier = composed {
    val fill = MaterialTheme.colorScheme.surfaceContainerLow
    val line = MaterialTheme.colorScheme.outlineVariant
    val corner = MaterialTheme.shapes.medium.topStart
    drawBehind {
        val radius = corner.toPx(size, this)
        val stroke = 1.dp.toPx()
        val past = radius + stroke
        val top = if (edge == CardEdge.Top) 0f else -past
        val bottom = if (edge == CardEdge.Bottom) size.height else size.height + past
        clipRect {
            drawRoundRect(fill, Offset(0f, top), Size(size.width, bottom - top), CornerRadius(radius))
            drawRoundRect(
                line,
                Offset(stroke / 2, top + stroke / 2),
                Size(size.width - stroke, bottom - top - stroke),
                CornerRadius(radius),
                style = Stroke(stroke),
            )
        }
    }
}

/** The rounded parts are at least as tall as the corner, so a corner never spills into the row beside it. */
private val PartMinHeight = Spacing.item + Spacing.tight

/**
 * A card's top part: [title] as [SectionCard]'s heading and [hint] in muted text under it. With
 * neither, only the card's rounded top edge.
 */
@Composable
fun CardTop(title: String?, hint: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().heightIn(min = PartMinHeight).cardPart(CardEdge.Top)
            .padding(start = Spacing.screen, end = Spacing.screen, top = if (title != null || hint != null) Spacing.screen else 0.dp),
    ) {
        if (title != null) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        }
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = if (title != null) Spacing.tight else 0.dp, bottom = Spacing.tight),
            )
        }
    }
}

/** A card's bottom part: its rounded, closed bottom edge. */
@Composable
fun CardBottom(modifier: Modifier = Modifier) {
    Spacer(modifier.fillMaxWidth().height(PartMinHeight).cardPart(CardEdge.Bottom))
}

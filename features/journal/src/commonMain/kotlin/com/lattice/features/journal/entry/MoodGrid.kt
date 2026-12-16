package com.lattice.features.journal.entry

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import com.lattice.core.ui.theme.Spacing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lattice.core.data.mood.Mood

/** The grid's axes and border, drawn over [ColorScheme.surfaceVariant]. */
internal fun ColorScheme.moodGridLines(): Color = outline

/**
 * The word for [mood]'s quadrant, as the grid shows it in that corner. A mood with no energy sits
 * on the middle line, so only its side is named.
 */
fun moodQuadrant(mood: Mood): String {
    val pleasant = mood.valence >= 0
    val energy = mood.energy ?: return if (pleasant) "pleasant" else "unpleasant"
    return when {
        pleasant && energy >= 0 -> "Excited"
        energy >= 0 -> "Tense"
        pleasant -> "Relaxed"
        else -> "Down"
    }
}

/** What TalkBack reads for the grid: the axes until a mood is set, then the mood's quadrant. */
fun moodGridDescription(mood: Mood?): String =
    if (mood == null) "Mood grid, not set. Across: unpleasant to pleasant. Up: calm to energetic."
    else "Mood grid, set: ${moodQuadrant(mood)}"

/**
 * Each corner's word and where it sits. Absolute (never mirrored): pleasant is on the right in
 * every layout direction, as [moodAt] reads a tap.
 */
private val CORNERS = listOf(
    AbsoluteAlignment.TopLeft to "Tense",
    AbsoluteAlignment.TopRight to "Excited",
    AbsoluteAlignment.BottomLeft to "Down",
    AbsoluteAlignment.BottomRight to "Relaxed",
)

/**
 * A 2D pad: valence on x (unpleasant to pleasant), energy on y (low at the bottom, high at the top).
 * Each quadrant is named in its corner ([moodQuadrant]). Tap or drag to set [mood]; [onChange]
 * gets values normalised by [Mood.fromGrid].
 */
@Composable
fun MoodGrid(mood: Mood?, onChange: (Mood) -> Unit, modifier: Modifier = Modifier) {
    val current by rememberUpdatedState(onChange)
    val axis = MaterialTheme.colorScheme.moodGridLines()
    val dot = MaterialTheme.colorScheme.primary
    val description = moodGridDescription(mood)
    val word = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(200.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
            .border(1.dp, axis, RoundedCornerShape(16.dp))
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures { current(moodAt(it, size)) }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { current(moodAt(it, size)) },
                    onDrag = { change, _ -> current(moodAt(change.position, size)) },
                )
            },
    ) {
        // Faint corner words; the grid's description already says them, so TalkBack skips them.
        for ((corner, text) in CORNERS) {
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = word,
                modifier = Modifier.align(corner).padding(Spacing.item).clearAndSetSemantics { testTag = "mood-corner-$text" },
            )
        }
        Canvas(Modifier.matchParentSize()) {
            drawLine(axis, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 2f)
            drawLine(axis, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2f)
            if (mood != null) {
                val x = ((mood.valence + 1) / 2).toFloat() * size.width
                val y = (1 - ((mood.energy ?: 0.0) + 1) / 2).toFloat() * size.height
                drawCircle(dot, radius = 14.dp.toPx(), center = Offset(x, y))
                if (mood.energy == null) {
                    drawCircle(dot, radius = 20.dp.toPx(), center = Offset(x, y), style = Stroke(2f))
                }
            }
        }
    }
}

private fun moodAt(p: Offset, size: IntSize): Mood {
    val v = (p.x / size.width) * 2.0 - 1.0
    val e = 1.0 - (p.y / size.height) * 2.0
    return Mood.fromGrid(v, e)
}

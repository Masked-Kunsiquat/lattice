package com.lattice.features.journal.entry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lattice.core.data.mood.Mood
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.mood_down
import com.lattice.features.journal.resources.mood_excited
import com.lattice.features.journal.resources.mood_grid_set
import com.lattice.features.journal.resources.mood_grid_unset
import com.lattice.features.journal.resources.mood_pleasant
import com.lattice.features.journal.resources.mood_relaxed
import com.lattice.features.journal.resources.mood_tense
import com.lattice.features.journal.resources.mood_unpleasant
import org.jetbrains.compose.resources.stringResource

/** The grid's axes and border, drawn over [ColorScheme.surfaceVariant]. */
internal fun ColorScheme.moodGridLines(): Color = outline

/**
 * The word for [mood]'s quadrant, as the grid shows it in that corner. A mood with no energy sits
 * on the middle line, so only its side is named.
 */
@Composable
fun moodQuadrant(mood: Mood): String {
    val pleasant = mood.valence >= 0
    val energy = mood.energy ?: return if (pleasant) stringResource(Res.string.mood_pleasant) else stringResource(Res.string.mood_unpleasant)
    return when {
        pleasant && energy >= 0 -> stringResource(Res.string.mood_excited)
        energy >= 0 -> stringResource(Res.string.mood_tense)
        pleasant -> stringResource(Res.string.mood_relaxed)
        else -> stringResource(Res.string.mood_down)
    }
}

/** What TalkBack reads for the grid: the axes until a mood is set, then the mood's quadrant. */
@Composable
fun moodGridDescription(mood: Mood?): String =
    if (mood == null) {
        stringResource(Res.string.mood_grid_unset)
    } else {
        stringResource(Res.string.mood_grid_set, moodQuadrant(mood))
    }

/**
 * Each corner: where it sits, its test tag (fixed, whatever the language) and its word. Absolute (never mirrored): pleasant is on the right in
 * every layout direction, as [moodAt] reads a tap.
 */
private val CORNERS = listOf(
    Triple(AbsoluteAlignment.TopLeft, "Tense", Res.string.mood_tense),
    Triple(AbsoluteAlignment.TopRight, "Excited", Res.string.mood_excited),
    Triple(AbsoluteAlignment.BottomLeft, "Down", Res.string.mood_down),
    Triple(AbsoluteAlignment.BottomRight, "Relaxed", Res.string.mood_relaxed),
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
        for ((corner, tag, text) in CORNERS) {
            Text(
                stringResource(text),
                style = MaterialTheme.typography.labelMedium,
                color = word,
                modifier = Modifier.align(corner).padding(Spacing.item).clearAndSetSemantics { testTag = "mood-corner-$tag" },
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

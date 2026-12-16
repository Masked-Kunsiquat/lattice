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
 * A 2D pad: valence on x (unpleasant to pleasant), energy on y (low at the bottom, high at the top).
 * Tap or drag to set [mood]; [onChange] gets values normalised by [Mood.fromGrid].
 */
@Composable
fun MoodGrid(mood: Mood?, onChange: (Mood) -> Unit, modifier: Modifier = Modifier) {
    val current by rememberUpdatedState(onChange)
    val axis = MaterialTheme.colorScheme.moodGridLines()
    val dot = MaterialTheme.colorScheme.primary
    val description = if (mood == null) "Mood grid, not set" else "Mood grid, set"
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

package com.lattice.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.data.mood.Face
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.face_awful
import com.lattice.core.ui.resources.face_bad
import com.lattice.core.ui.resources.face_good
import com.lattice.core.ui.resources.face_great
import com.lattice.core.ui.resources.face_meh
import com.lattice.core.ui.components.face.MoodFace
import com.lattice.core.ui.components.face.carriesColour
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.LocalMoodFaceStyle
import org.jetbrains.compose.resources.stringResource

/** The emoji for a mood [Face]. Moves into the Emoji style when the last screen using it draws a [MoodFace]. */
fun Face.emoji(): String = when (this) {
    Face.AWFUL -> "\uD83D\uDE23"
    Face.BAD -> "\uD83D\uDE41"
    Face.MEH -> "\uD83D\uDE10"
    Face.GOOD -> "\uD83D\uDE42"
    Face.GREAT -> "\uD83D\uDE04"
}

/** The spoken label for a mood [Face]. */
@Composable
fun Face.label(): String = when (this) {
    Face.AWFUL -> stringResource(Res.string.face_awful)
    Face.BAD -> stringResource(Res.string.face_bad)
    Face.MEH -> stringResource(Res.string.face_meh)
    Face.GOOD -> stringResource(Res.string.face_good)
    Face.GREAT -> stringResource(Res.string.face_great)
}

/**
 * A row of five face buttons, worst to best. Each is a 48dp+ touch target. [selected] is
 * highlighted; tapping a face calls [onSelect] (the timeline uses it to start a check-in).
 * [label] names the row for TalkBack when a screen has more than one ("From mood: Good").
 * [colored] rings each face in its mood colour (the timeline's, so its row bars can be learned); a drawn
 * style already wears its colour, so only Emoji is ringed. A selected face keeps its highlight and ring in every style.
 * [enabled] false turns every face off (the composer, while it saves).
 * [dimOthers] fades the faces that aren't [selected] once one is (the check-in); they stay tappable.
 */
@Composable
fun MoodFaces(
    selected: Face?,
    onSelect: (Face) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    colored: Boolean = false,
    enabled: Boolean = true,
    dimOthers: Boolean = false,
) {
    val style = LocalMoodFaceStyle.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Face.entries.forEach { face ->
            val isSelected = face == selected
            val spoken = face.label()
            val description = label?.let { "$it: $spoken" } ?: spoken
            // A drawn face carries its own colour, so it needs no disc and no ring until it is selected.
            val drawnFace = style.carriesColour
            Surface(
                modifier = Modifier
                    .alpha(if (dimOthers && selected != null && !isSelected) DIMMED_ALPHA else 1f)
                    .widthIn(min = 56.dp)
                    .heightIn(min = 56.dp)
                    .semantics { contentDescription = description }
                    .selectable(selected = isSelected, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(face) }),
                shape = CircleShape,
                color = when {
                    isSelected -> MaterialTheme.colorScheme.primaryContainer
                    drawnFace -> Color.Transparent
                    else -> MaterialTheme.colorScheme.surfaceVariant
                },
                border = when {
                    isSelected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                    colored && !drawnFace -> BorderStroke(2.dp, LocalMoodColors.current.of(face))
                    else -> null
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    MoodFace(face, if (drawnFace) DRAWN_FACE_SIZE else EMOJI_FACE_SIZE, style = style)
                }
            }
        }
    }
}

/** A drawn face in the picker row. */
private val DRAWN_FACE_SIZE = 44.dp

/** Today's 30 sp emoji, as dp: the glyph is 0.8 of its box. */
private val EMOJI_FACE_SIZE = 37.5.dp

private const val DIMMED_ALPHA = 0.5f

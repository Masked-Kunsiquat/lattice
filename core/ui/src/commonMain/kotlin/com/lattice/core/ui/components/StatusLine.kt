package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.platform.reducedMotion
import com.lattice.core.ui.theme.LocalStatusColors
import com.lattice.core.ui.theme.Spacing

/** The state a [StatusLine] reports: each has its own colour and icon. */
enum class StatusKind { Good, Working, Attention, Problem }

/**
 * The state of something (a setup, a backup, a permission; #168) as an icon and [text], both in
 * the [kind]'s colour (`StatusColors`, `error` for a problem). Colour is never the only signal:
 * the icon and the words carry the state too. The icon is decorative (no description, the
 * spinner's progress cleared), so TalkBack reads only [text]. The row does not merge its own
 * semantics: inside a clickable row (the Settings home's) a merging child would be a second
 * TalkBack stop instead of part of the row. Form errors stay plain `error` text, not a status line.
 */
@Composable
fun StatusLine(kind: StatusKind, text: String, modifier: Modifier = Modifier) {
    val colour = kind.colour()
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.tight),
        verticalAlignment = Alignment.Top,
    ) {
        val style = MaterialTheme.typography.bodyMedium
        val tag = Modifier.testTag("status-icon-${kind.name.lowercase()}")
        // The icon sits on the first line, centred in a box one line tall, so a wrapped line keeps it
        // beside its first words instead of halfway down the text (at any font scale).
        // Through px: TextUnit.toDp() is restricted to Compose's own library (lint RestrictedApi).
        Box(Modifier.height(with(LocalDensity.current) { style.lineHeight.toPx().toDp() }), contentAlignment = Alignment.Center) {
            when (kind) {
                StatusKind.Working -> Box(tag.size(IconSize), contentAlignment = Alignment.Center) {
                    // Its progress semantics would be read beside the words; the words already say it's working.
                    val spinner = Modifier.size(16.dp).clearAndSetSemantics {}
                    if (reducedMotion()) {
                        CircularProgressIndicator(progress = { 0.75f }, modifier = spinner, color = colour, strokeWidth = 2.dp)
                    } else {
                        CircularProgressIndicator(modifier = spinner, color = colour, strokeWidth = 2.dp)
                    }
                }

                else -> Icon(
                    when (kind) {
                        StatusKind.Good -> LatticeIcons.CheckCircle
                        StatusKind.Attention -> LatticeIcons.Warning
                        else -> LatticeIcons.Error
                    },
                    contentDescription = null,
                    tint = colour,
                    modifier = tag.size(IconSize),
                )
            }
        }
        Text(text, color = colour, style = style, fontWeight = FontWeight.Medium)
    }
}

/** This kind's colour: the fixed `StatusColors` tone, or the scheme's `error` for a problem. */
@Composable
fun StatusKind.colour(): Color {
    val tones = LocalStatusColors.current
    return when (this) {
        StatusKind.Good -> tones.good
        StatusKind.Working -> tones.working
        StatusKind.Attention -> tones.attention
        StatusKind.Problem -> MaterialTheme.colorScheme.error
    }
}

private val IconSize = 18.dp

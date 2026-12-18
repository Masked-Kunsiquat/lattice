package com.lattice.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A person's initials: the first letter of each of the first two words that have one, uppercased
 * ("Sam Lee" is "SL", "@jo smith" is "JS"); "?" when the name has no letter.
 */
fun initialsOf(name: String): String {
    val letters = name.split(' ', '\t', '\n')
        .mapNotNull { word -> word.firstOrNull { it.isLetter() } }
        .take(2)
    return if (letters.isEmpty()) "?" else letters.joinToString("") { it.uppercase() }
}

/**
 * A round face with [name]'s initials on one of the theme's container colours, chosen by [seed]
 * (a person's id, so it stays the same). Decorative: the name next to it says who it is. A photo
 * of the person (#128) would take its place.
 */
@Composable
fun InitialsFace(name: String, seed: Long, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (((seed % 3) + 3) % 3) {
        0L -> scheme.primaryContainer to scheme.onPrimaryContainer
        1L -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Box(
        modifier.size(size).clip(CircleShape).background(container).clearAndSetSemantics { hideFromAccessibility() },
        contentAlignment = Alignment.Center,
    ) {
        Text(initialsOf(name), color = content, style = if (size >= 56.dp) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium)
    }
}

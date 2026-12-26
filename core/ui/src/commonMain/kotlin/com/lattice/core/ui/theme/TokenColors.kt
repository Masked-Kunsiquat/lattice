package com.lattice.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.lattice.core.data.tokens.TokenKind

/**
 * The color of a rendered token in an entry's text (#129): people, places and contexts each their
 * own theme color, trackers muted. Text color only, so a search highlight still shows on top.
 */
@Composable
fun tokenColor(kind: TokenKind): Color = when (kind) {
    TokenKind.PERSON -> MaterialTheme.colorScheme.primary
    TokenKind.PLACE -> MaterialTheme.colorScheme.secondary
    TokenKind.CONTEXT -> MaterialTheme.colorScheme.tertiary
    TokenKind.TRACKER -> MaterialTheme.colorScheme.onSurfaceVariant
}

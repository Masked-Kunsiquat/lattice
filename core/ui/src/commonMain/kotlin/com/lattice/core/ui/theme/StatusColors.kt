package com.lattice.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The tones of a status line (#168): good (a green), working (a blue) and attention (an amber);
 * a problem uses the colour scheme's `error`. They are fixed, never taken from the colour scheme:
 * Lattice's primary is itself amber, so "working = primary" would look like attention, and with
 * dynamic colour primary can land on green, near good. Each is readable as text on `surface` and
 * `surfaceContainerLow` (at least 4.5:1) and all four stay apart (`StatusColorsTest`); dynamic
 * surfaces stay near neutral, so the fixed tones hold there too.
 */
@Immutable
data class StatusColors(
    val good: Color,
    val working: Color,
    val attention: Color,
)

val darkStatusColors = StatusColors(
    good = Color(0xFF6FD08C),
    working = Color(0xFF8CC4FF),
    attention = Color(0xFFF2C14E),
)

val lightStatusColors = StatusColors(
    good = Color(0xFF1B7A3A),
    working = Color(0xFF1F62B8),
    attention = Color(0xFF8A5300),
)

/** The status tones of the current [LatticeTheme]. */
val LocalStatusColors = staticCompositionLocalOf { darkStatusColors }

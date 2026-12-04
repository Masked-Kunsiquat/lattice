package com.lattice.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

/**
 * The platform's dynamic (wallpaper-derived) color scheme, or `null` when the platform has none.
 * Android returns Material You on API 31+; JVM and iOS always return `null`.
 */
@Composable
internal expect fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme?

/** Aligns the system bars' icon appearance with [darkTheme]. A no-op where there are no system bars. */
@Composable
internal expect fun SystemBarAppearance(darkTheme: Boolean)

/** Whether [platformDynamicColorScheme] can return a scheme here (Android 12+); `false` elsewhere. */
expect val supportsDynamicColor: Boolean

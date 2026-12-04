package com.lattice.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

@Composable
internal actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? = null

@Composable
internal actual fun SystemBarAppearance(darkTheme: Boolean) {
}

actual val supportsDynamicColor: Boolean = false

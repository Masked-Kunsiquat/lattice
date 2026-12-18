package com.lattice.core.ui.platform

import androidx.compose.runtime.Composable

/** The desktop build (tests) has no such setting. */
@Composable
actual fun reducedMotion(): Boolean = false

package com.lattice.core.ui.platform

import androidx.compose.runtime.Composable

/** The desktop build is for tests. */
@Composable
actual fun PrivateScreen() = Unit

@Composable
actual fun rememberSecretCopy(): (String) -> Unit = {}

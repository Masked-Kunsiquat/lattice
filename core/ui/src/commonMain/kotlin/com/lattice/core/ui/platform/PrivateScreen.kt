package com.lattice.core.ui.platform

import androidx.compose.runtime.Composable

/** While it is composed, nothing on the screen can be captured (Android: screenshots, recordings and the list of recent apps). */
@Composable
expect fun PrivateScreen()

/** Copies a text that must not be shown again: Android is told that it is sensitive, so its own preview hides it. */
@Composable
expect fun rememberSecretCopy(): (String) -> Unit

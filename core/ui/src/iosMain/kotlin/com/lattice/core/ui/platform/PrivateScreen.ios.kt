package com.lattice.core.ui.platform

import androidx.compose.runtime.Composable
import platform.UIKit.UIPasteboard

/** iOS has no switch for it. */
@Composable
actual fun PrivateScreen() = Unit

@Composable
actual fun rememberSecretCopy(): (String) -> Unit = { UIPasteboard.generalPasteboard.string = it }

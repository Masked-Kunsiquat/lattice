package com.lattice.core.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

@Composable
actual fun reducedMotion(): Boolean = remember { UIAccessibilityIsReduceMotionEnabled() }

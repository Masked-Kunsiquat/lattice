package com.lattice.core.ui.platform

import androidx.compose.runtime.Composable

/** Whether the system asks for no animations (Android "Remove animations", iOS "Reduce Motion"). */
@Composable
expect fun reducedMotion(): Boolean

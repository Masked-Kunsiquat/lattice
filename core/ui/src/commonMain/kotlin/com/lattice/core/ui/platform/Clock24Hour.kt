package com.lattice.core.ui.platform

import androidx.compose.runtime.Composable

/** Whether the system's clock is a 24-hour one, read again each time the app comes back. */
@Composable
expect fun systemUses24HourClock(): Boolean

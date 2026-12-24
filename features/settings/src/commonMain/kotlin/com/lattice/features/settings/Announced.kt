package com.lattice.features.settings

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

/**
 * A result that appears in place, read out by TalkBack when it appears or changes (a polite live
 * region over its merged text; a button inside stays its own stop). Feature review on #184.
 */
internal fun Modifier.announced(): Modifier = semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }

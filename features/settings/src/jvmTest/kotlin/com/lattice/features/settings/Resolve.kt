package com.lattice.features.settings

import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.resolve
import kotlinx.coroutines.runBlocking

/** The English text of a view model's message, as the screen would show it; null stays null. */
fun UiText?.english(): String? = this?.let { runBlocking { it.resolve() } }

package com.lattice.features.people

import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.resolve
import kotlinx.coroutines.runBlocking

/** A message as the owner reads it in English, for assertions. */
fun UiText?.english(): String? = this?.let { runBlocking { it.resolve() } }

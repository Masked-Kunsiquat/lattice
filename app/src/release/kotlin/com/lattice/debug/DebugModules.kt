package com.lattice.debug

import org.koin.core.module.Module

/** Release builds bind no debug tools. */
val debugModules: List<Module> = emptyList()

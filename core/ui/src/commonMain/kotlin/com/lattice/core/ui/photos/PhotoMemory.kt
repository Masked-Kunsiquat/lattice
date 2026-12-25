package com.lattice.core.ui.photos

/**
 * Gives back the memory that shown photos are kept in. Checking a backup password needs 128 MB for a
 * moment (#195), half of what some phones give an app; photos are simply read again.
 */
fun interface PhotoMemory {
    fun free()
}

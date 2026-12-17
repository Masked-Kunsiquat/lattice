package com.lattice.core.data.util

/**
 * The first [T] in this error's cause chain, the error itself included; null if there is none.
 * A chain that loops back on itself is walked once.
 */
inline fun <reified T : Throwable> Throwable.findCause(): T? {
    val seen = mutableListOf<Throwable>()
    var t: Throwable? = this
    while (t != null && seen.none { it === t }) {
        if (t is T) return t
        seen += t
        t = t.cause
    }
    return null
}

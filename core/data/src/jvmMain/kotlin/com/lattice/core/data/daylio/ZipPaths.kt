package com.lattice.core.data.daylio

internal actual object ZipPaths {
    /** A desktop JVM has no such check. */
    actual fun allowLeadingSlash() = Unit
}

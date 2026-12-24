package com.lattice.features.settings

/** The app's own facts for the Settings home's footer (#168). */
interface AppInfo {
    /**
     * Bound by the Android app from its package's version; unbound elsewhere, which hides the
     * footer's version line.
     */
    val versionName: String
}

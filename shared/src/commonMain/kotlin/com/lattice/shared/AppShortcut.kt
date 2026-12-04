package com.lattice.shared

/** Launcher shortcuts the app routes. */
enum class AppShortcut { CHECK_IN }

/**
 * One delivery of a shortcut. Deliberately not a data class: each delivery is a distinct value,
 * so tapping the same shortcut twice routes twice.
 */
class ShortcutRequest(val shortcut: AppShortcut)

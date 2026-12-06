package com.lattice.shared

/** Launcher shortcuts and notification taps the app routes. */
enum class AppShortcut { CHECK_IN, TODAY }

/**
 * One delivery of a shortcut. Deliberately not a data class: each delivery is a distinct value,
 * so tapping the same shortcut twice routes twice.
 */
class ShortcutRequest(val shortcut: AppShortcut)

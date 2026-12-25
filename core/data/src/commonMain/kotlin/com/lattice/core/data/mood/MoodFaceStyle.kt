package com.lattice.core.data.mood

/** How the five mood faces are drawn. The choice is stored by name: never rename an entry. */
enum class MoodFaceStyle {
    SHAPES,
    ROUND,
    LINE,
    EMOJI,
    ;

    companion object {
        val DEFAULT = SHAPES

        /** The style stored as [name]; [DEFAULT] for null or a name this version doesn't know. */
        fun ofName(name: String?): MoodFaceStyle = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

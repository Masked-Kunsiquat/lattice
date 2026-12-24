package com.lattice.core.data.settings

import com.lattice.core.data.mood.MoodFaceStyle
import kotlinx.coroutines.flow.Flow

/** How the app looks, as the owner chose it. On the phone only: not in the database, not exported. */
interface AppearanceSettings {
    /** The chosen style; [MoodFaceStyle.DEFAULT] when none is stored, or the stored one is unknown or unreadable. */
    val moodFaces: Flow<MoodFaceStyle>

    suspend fun setMoodFaces(style: MoodFaceStyle)
}

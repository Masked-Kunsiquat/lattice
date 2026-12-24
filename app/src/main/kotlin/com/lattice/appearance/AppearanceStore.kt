package com.lattice.appearance

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.data.settings.AppearanceSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.appearanceStore by preferencesDataStore(name = "appearance")

private val MOOD_FACES = stringPreferencesKey("mood_faces")

/** The appearance preferences in their own DataStore ("appearance"). Not in the database and not backed up. */
class AppearanceStore internal constructor(
    private val store: DataStore<Preferences>,
) : AppearanceSettings {

    constructor(context: Context) : this(context.applicationContext.appearanceStore)

    /** An unreadable file counts as empty, so the app opens with the default style. */
    override val moodFaces: Flow<MoodFaceStyle> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { MoodFaceStyle.ofName(it[MOOD_FACES]) }

    override suspend fun setMoodFaces(style: MoodFaceStyle) {
        store.edit { it[MOOD_FACES] = style.name }
    }
}

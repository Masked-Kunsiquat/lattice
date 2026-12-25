package com.lattice.appearance

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lattice.core.data.model.PeopleSort
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.data.settings.AppearanceSettings
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen

private val Context.appearanceStore by preferencesDataStore(name = "appearance")

private val MOOD_FACES = stringPreferencesKey("mood_faces")
private val PEOPLE_SORT = stringPreferencesKey("people_sort")

/** The appearance preferences in their own DataStore ("appearance"). Not in the database and not backed up. */
class AppearanceStore internal constructor(
    private val store: DataStore<Preferences>,
    private val firstRetryMs: Long = 1_000,
) : AppearanceSettings {

    constructor(context: Context) : this(context.applicationContext.appearanceStore)

    /**
     * An unreadable file counts as empty, so the app opens with the defaults. The read is then
     * tried again, ever more slowly, so a later save still reaches the screens already showing.
     */
    private val preferences: Flow<Preferences> = store.data
        .retryWhen { e, attempt ->
            if (e !is IOException) return@retryWhen false
            emit(emptyPreferences())
            delay(firstRetryMs shl attempt.coerceAtMost(MAX_BACKOFF_STEPS).toInt())
            true
        }

    override val moodFaces: Flow<MoodFaceStyle> = preferences.map { MoodFaceStyle.ofName(it[MOOD_FACES]) }.distinctUntilChanged()

    override suspend fun setMoodFaces(style: MoodFaceStyle) {
        store.edit { it[MOOD_FACES] = style.name }
    }

    override val peopleSort: Flow<PeopleSort> = preferences.map { PeopleSort.ofName(it[PEOPLE_SORT]) }.distinctUntilChanged()

    override suspend fun setPeopleSort(sort: PeopleSort) {
        store.edit { it[PEOPLE_SORT] = sort.name }
    }

    private companion object {
        /** The wait doubles this many times, so tries settle at about one a minute. */
        const val MAX_BACKOFF_STEPS = 6L
    }
}

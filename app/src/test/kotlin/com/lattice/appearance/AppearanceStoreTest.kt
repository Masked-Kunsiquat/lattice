package com.lattice.appearance

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lattice.core.data.mood.MoodFaceStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class AppearanceStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun dataStore() =
        PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("appearance.preferences_pb") }

    @After fun tearDown() = scope.cancel()

    @Test fun theDefaultIsShapes() = runBlocking {
        assertEquals(MoodFaceStyle.SHAPES, AppearanceStore(dataStore()).moodFaces.first())
    }

    @Test fun aChoiceIsReadBackByANewStore() = runBlocking {
        AppearanceStore(dataStore()).setMoodFaces(MoodFaceStyle.LINE)
        scope.cancel()
        val reopened = PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
            folder.root.resolve("appearance.preferences_pb")
        }
        assertEquals(MoodFaceStyle.LINE, AppearanceStore(reopened).moodFaces.first())
    }

    @Test fun anUnknownNameIsShapes() = runBlocking {
        val data = dataStore()
        data.edit { it[stringPreferencesKey("mood_faces")] = "SPARKLE" }
        assertEquals(MoodFaceStyle.SHAPES, AppearanceStore(data).moodFaces.first())
    }

    @Test fun anUnreadableFileIsShapes() = runBlocking {
        val broken = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("unreadable") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("unreadable")
        }
        assertEquals(MoodFaceStyle.SHAPES, AppearanceStore(broken).moodFaces.first())
    }
}

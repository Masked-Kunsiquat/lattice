package com.lattice.appearance

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lattice.core.data.model.PeopleSort
import com.lattice.core.data.mood.MoodFaceStyle
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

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
        // Waits for the end: DataStore lets go of the file only once its scope is done, and refuses a second store until then.
        scope.coroutineContext.job.cancelAndJoin()
        val reopened = PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
            folder.root.resolve("appearance.preferences_pb")
        }
        assertEquals(MoodFaceStyle.LINE, AppearanceStore(reopened).moodFaces.first())
    }

    @Test fun thePeopleSortIsKeptBesideTheFaces() = runBlocking {
        val store = AppearanceStore(dataStore())
        assertEquals(PeopleSort.RECENT, store.peopleSort.first())
        store.setMoodFaces(MoodFaceStyle.LINE)
        store.setPeopleSort(PeopleSort.NAME_ZA)
        assertEquals(PeopleSort.NAME_ZA, store.peopleSort.first())
        assertEquals(MoodFaceStyle.LINE, store.moodFaces.first())
    }

    @Test fun anUnknownNameIsShapes() = runBlocking {
        val data = dataStore()
        data.edit { it[stringPreferencesKey("mood_faces")] = "SPARKLE" }
        assertEquals(MoodFaceStyle.SHAPES, AppearanceStore(data).moodFaces.first())
    }

    /** CodeRabbit on #188: a collector already running must see a choice saved after the file can be read again. */
    @Test fun aCollectorRecoversFromAFailedRead() = runBlocking {
        val good = dataStore()
        var failures = 2
        val flaky = object : DataStore<Preferences> by good {
            override val data: Flow<Preferences> = flow {
                if (failures-- > 0) throw IOException("unreadable for a moment")
                emitAll(good.data)
            }
        }
        val store = AppearanceStore(flaky, firstRetryMs = 1)
        val seen = async { withTimeout(5_000) { store.moodFaces.take(2).toList() } }
        delay(50)
        store.setMoodFaces(MoodFaceStyle.LINE)
        assertEquals(listOf(MoodFaceStyle.SHAPES, MoodFaceStyle.LINE), seen.await())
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

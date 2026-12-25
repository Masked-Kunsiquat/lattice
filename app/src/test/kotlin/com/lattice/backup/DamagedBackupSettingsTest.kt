package com.lattice.backup

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A damaged automatic backup settings file asks for the folder again, and can be written again. */
class DamagedBackupSettingsTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val folderUri = stringPreferencesKey("folder_uri")
    private val lost = booleanPreferencesKey("folder_lost")

    private fun damaged(handler: ReplaceFileCorruptionHandler<Preferences>?): DataStore<Preferences> {
        val file = folder.root.resolve("auto_backup.preferences_pb")
        file.writeBytes(ByteArray(64) { 0xFF.toByte() })
        return PreferenceDataStoreFactory.create(corruptionHandler = handler, scope = scope) { file }
    }

    @After fun tearDown() = scope.cancel()

    @Test fun theFolderCountsAsLostAndCanBeChosenAgain() = runBlocking {
        val store = damaged(ReplaceFileCorruptionHandler { damagedAutoBackupSettings() })
        assertEquals(true, store.data.first()[lost])
        assertNull(store.data.first()[folderUri])
        store.edit { it[folderUri] = "content://folder" }
        assertEquals("content://folder", store.data.first()[folderUri])
    }

    /** Why the replacement is there: without it even choosing a folder fails. */
    @Test fun withoutAReplacementTheFileStaysUnusable() {
        val store = damaged(handler = null)
        assertThrows(CorruptionException::class.java) { runBlocking { store.data.first() } }
        assertThrows(CorruptionException::class.java) { runBlocking { store.edit { it[folderUri] = "content://folder" } } }
    }
}

package com.lattice.features.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Instant

/** In-memory [AutoBackupSettings]. [simulateLost] does what the worker does when the folder is gone. */
class FakeAutoBackupSettings : AutoBackupSettings {
    private val folder = MutableStateFlow<String?>(null)
    private val last = MutableStateFlow<Instant?>(null)
    private val lost = MutableStateFlow(false)
    var failNextSet: Exception? = null
    val setCalls = mutableListOf<String?>()

    override val folderUri: StateFlow<String?> get() = folder
    override val lastBackup: StateFlow<Instant?> get() = last
    override val folderLost: StateFlow<Boolean> get() = lost

    override suspend fun setFolder(uri: String?) {
        failNextSet?.let { failNextSet = null; throw it }
        setCalls += uri
        folder.value = uri
        lost.value = false
    }

    fun simulateLost() { folder.value = null; lost.value = true }
    fun simulateBackup(at: Instant) { last.value = at }
}

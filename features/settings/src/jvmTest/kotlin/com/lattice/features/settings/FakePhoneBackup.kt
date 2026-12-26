package com.lattice.features.settings

import com.lattice.core.data.backup.BackupSource
import kotlinx.coroutines.flow.MutableStateFlow

class FakePhoneBackup(initial: PhoneBackupState? = null) : PhoneBackup {
    override val state = MutableStateFlow(initial)
    var failure: Exception? = null
    val calls = mutableListOf<String>()

    override suspend fun refresh() = call("refresh")

    override suspend fun read(use: suspend (BackupSource) -> Unit) {
        call("read")
        use(BackupSource { -1 })
    }

    override suspend fun decline() {
        call("decline")
        state.value = state.value?.copy(asks = false)
    }

    override suspend fun restored() {
        call("restored")
        state.value = PhoneBackupState()
    }

    override suspend fun makeNow() = call("make")

    private fun call(name: String) {
        calls += name
        failure?.let { throw it }
    }
}

package com.lattice.backup

import android.content.Context
import com.lattice.core.data.backup.BackupEncryption
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.EncryptionUnreadableException
import com.lattice.core.data.time.AppClock
import com.lattice.features.settings.PhoneBackup
import com.lattice.features.settings.PhoneBackupState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** [PhoneBackup] on Android: [PhoneBackupFiles], made only while backups are encrypted. */
class AndroidPhoneBackup internal constructor(
    private val files: PhoneBackupFiles,
    private val cloudLimit: () -> Long,
    private val transfer: BackupTransfer,
    private val encryption: BackupEncryption,
    private val scheduler: BackupScheduler?,
    private val clock: AppClock,
) : PhoneBackup {
    constructor(context: Context, transfer: BackupTransfer, encryption: BackupEncryption, scheduler: BackupScheduler, clock: AppClock) : this(
        PhoneBackupFiles(File(context.applicationContext.filesDir, PHONE_BACKUP), context.applicationContext.noBackupFilesDir),
        { cloudLimit(context.applicationContext) },
        transfer,
        encryption,
        scheduler,
        clock,
    )

    private val _state = MutableStateFlow<PhoneBackupState?>(null)
    override val state: StateFlow<PhoneBackupState?> = _state.asStateFlow()

    override suspend fun refresh() = withContext(Dispatchers.IO) { _state.value = files.state() }

    override suspend fun read(use: suspend (BackupSource) -> Unit) = withContext(Dispatchers.IO) {
        files.arrived().inputStream().use { input -> use(BackupSource(input::read)) }
    }

    override suspend fun decline() = change { files.decline() }

    override suspend fun restored() = change { files.restored() }

    override suspend fun makeNow() {
        scheduler?.runPhoneBackupNow()
    }

    private suspend fun change(work: suspend () -> Unit) {
        withContext(Dispatchers.IO) { work() }
        refresh()
    }

    /** New files, from the journal as it is now. Never readable ones: without encryption there are none. */
    suspend fun make() = change {
        when (encryption.state.first()) {
            EncryptionState.Off -> return@change
            EncryptionState.Unreadable -> throw EncryptionUnreadableException()
            is EncryptionState.On -> Unit
        }
        files.make(clock.today(), cloudLimit(), stillEncrypted = { encryption.state.first() != EncryptionState.Off }) { photos, sink ->
            transfer.exportAs(encrypted = true, photos, sink)
        }
    }

    /** Keeps the daily job and the files in step with whether backups are encrypted, for as long as the process lives. */
    suspend fun follow() {
        encryption.state.collect { state ->
            when (state) {
                is EncryptionState.On -> scheduler?.schedulePhoneBackup()

                EncryptionState.Off -> {
                    scheduler?.cancelPhoneBackup()
                    change { files.remove() }
                }

                // What is there still opens with the password it was made with.
                EncryptionState.Unreadable -> Unit
            }
        }
    }
}

package com.lattice.backup

import android.content.Context
import android.util.Log
import com.lattice.core.data.backup.BackupEncryption
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.EncryptionUnreadableException
import com.lattice.core.data.time.AppClock
import com.lattice.features.settings.PhoneBackup
import com.lattice.features.settings.PhoneBackupState
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val TAG = "PhoneBackup"

/** [PhoneBackup] on Android: [PhoneBackupFiles], made only while backups are encrypted. */
class AndroidPhoneBackup internal constructor(
    private val files: PhoneBackupFiles,
    private val cloudLimit: () -> Long,
    private val transfer: BackupTransfer,
    private val encryption: BackupEncryption,
    private val scheduler: BackupScheduler?,
    private val clock: AppClock,
    private val warn: (String) -> Unit,
) : PhoneBackup {
    constructor(context: Context, transfer: BackupTransfer, encryption: BackupEncryption, scheduler: BackupScheduler, clock: AppClock) : this(
        PhoneBackupFiles(File(context.applicationContext.filesDir, PHONE_BACKUP), context.applicationContext.noBackupFilesDir),
        { cloudLimit(context.applicationContext) },
        transfer,
        encryption,
        scheduler,
        clock,
        { Log.w(TAG, it) },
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

    /** A failure may have changed something too, so what is shown is read again either way. */
    private suspend fun change(work: suspend () -> Unit) {
        try {
            withContext(Dispatchers.IO) { work() }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            try {
                refresh()
            } catch (again: CancellationException) {
                again.addSuppressed(e)
                throw again
            } catch (again: Exception) {
                e.addSuppressed(again)
            }
            throw e
        }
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

    /**
     * Keeps the daily job and the files in step with whether backups are encrypted, for as long as the
     * process lives. What fails is tried again, ever more slowly, until it works or the setting changes.
     */
    suspend fun follow(retryAfter: Duration = 1.minutes) {
        encryption.state.collectLatest { state ->
            var wait = retryAfter
            while (true) {
                try {
                    follow(state)
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    warn("could not follow the encryption setting: ${e::class.java.simpleName}")
                }
                delay(wait)
                wait = minOf(wait * 2, 1.hours)
            }
        }
    }

    private suspend fun follow(state: EncryptionState) {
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

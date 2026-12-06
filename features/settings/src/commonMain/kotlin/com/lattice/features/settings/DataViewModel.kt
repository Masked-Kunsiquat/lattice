package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.backup.BackupCodec
import com.lattice.core.data.backup.BackupDocument
import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The counts an import confirmation shows: what the file holds, which replaces everything. */
data class ImportPreview(val entries: Int, val people: Int, val trackers: Int) {
    val question: String get() = "Replace everything with: $entries entries, $people people, $trackers trackers?"
}

/**
 * [message] is the last outcome to show (export done or failed, a refused file, a failed import).
 * [pendingImport] is set while a decoded file waits for confirmation. [imported] turns true once
 * the database has been replaced; the app must then restart (see DataScreen).
 */
data class DataUiState(
    val busy: Boolean = false,
    val message: String? = null,
    val pendingImport: ImportPreview? = null,
    val imported: Boolean = false,
)

/** Shown when the worker cleared an unusable backup folder. */
const val BACKUP_FOLDER_LOST_MESSAGE = "Backup folder no longer available \u2014 choose it again"

/** The "Automatic backup folder" section: the folder, the last success, and what went wrong. */
data class AutoBackupUiState(
    val folderUri: String? = null,
    val lastBackup: Instant? = null,
    /** [lastBackup] as `yyyy-MM-dd HH:mm` in the clock's zone. */
    val lastBackupText: String? = null,
    val folderLost: Boolean = false,
    val error: String? = null,
    /** The settings could not be read: the section shows a message and Retry, not the folder buttons. */
    val loadError: Boolean = false,
) {
    /** Set only while the folder is off because it was lost, not because the user cleared it. */
    val lostMessage: String? get() = if (folderLost && folderUri == null) BACKUP_FOLDER_LOST_MESSAGE else null
}

/** Export and import of the whole journal, and the automatic backup folder. */
@OptIn(ExperimentalCoroutinesApi::class)
class DataViewModel(
    private val backup: BackupRepository,
    private val clock: AppClock,
    private val autoBackupSettings: AutoBackupSettings,
) : ViewModel() {
    private val autoBackupError = MutableStateFlow<String?>(null)
    // Each Retry re-subscribes to the settings.
    private val autoBackupAttempt = MutableStateFlow(0)

    private data class StoredBackup(val folder: String?, val last: Instant?, val lost: Boolean)

    /** The stored settings; null when they could not be read (never defaults: those would read as "off"). */
    private val storedBackup: Flow<StoredBackup?> = autoBackupAttempt.flatMapLatest {
        combine(autoBackupSettings.folderUri, autoBackupSettings.lastBackup, autoBackupSettings.folderLost) { folder, last, lost ->
            StoredBackup(folder, last, lost) as StoredBackup?
        }.catch { e ->
            if (e is CancellationException) throw e
            emit(null)
        }
    }

    val autoBackup: StateFlow<AutoBackupUiState> = combine(storedBackup, autoBackupError) { stored, error ->
        if (stored == null) {
            AutoBackupUiState(error = error, loadError = true)
        } else {
            AutoBackupUiState(stored.folder, stored.last, stored.last?.let(::formatInstant), stored.lost, error)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AutoBackupUiState())

    /** Reads the automatic backup settings again after [AutoBackupUiState.loadError]. */
    fun retryAutoBackupLoad() {
        autoBackupAttempt.update { it + 1 }
    }

    private fun formatInstant(instant: Instant): String {
        val t = instant.toLocalDateTime(clock.timeZone())
        return "${t.date} ${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
    }

    /** Turns automatic backup on for the picked folder [treeUri]. */
    fun chooseBackupFolder(treeUri: String) = setBackupFolder(treeUri)

    /** Turns automatic backup off. */
    fun clearBackupFolder() = setBackupFolder(null)

    fun clearBackupFolderError() {
        autoBackupError.value = null
    }

    private fun setBackupFolder(uri: String?) {
        autoBackupError.value = null
        viewModelScope.launch {
            try {
                autoBackupSettings.setFolder(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                autoBackupError.value = "Could not use that folder: ${e.message ?: "unknown error"}."
            }
        }
    }

    private val _state = MutableStateFlow(DataUiState())
    val state: StateFlow<DataUiState> = _state.asStateFlow()

    /** The decoded file behind [DataUiState.pendingImport]. */
    private var pendingDoc: BackupDocument? = null

    /** `lattice-export-<yyyy-MM-dd>.json`, dated by [AppClock.today]. */
    fun exportFileName(): String = "lattice-export-${clock.today()}.json"

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    /** Takes a consistent snapshot, encodes it and hands the bytes to [write] (the chosen file). */
    fun export(write: suspend (ByteArray) -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val message = try {
                val doc = backup.snapshot()
                val bytes = withContext(Dispatchers.Default) { BackupCodec.encode(doc) }
                write(bytes)
                "Exported ${doc.entries.size} entries, ${doc.people.size} people, ${doc.trackers.size} trackers."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Export failed: ${e.message ?: "unknown error"}. Nothing was written."
            }
            _state.update { it.copy(busy = false, message = message) }
        }
    }

    /** Reads the picked file with [read], then continues as [import]. */
    fun importFrom(read: suspend () -> ByteArray) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val bytes = try {
                read()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, message = "Could not read the file: ${e.message ?: "unknown error"}. Nothing was changed.") }
                return@launch
            }
            decode(bytes)
        }
    }

    /**
     * Decodes [bytes]. A refused file sets [DataUiState.message] to the reason and changes
     * nothing; a good one sets [DataUiState.pendingImport] and waits for [confirmImport].
     */
    fun import(bytes: ByteArray) {
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch { decode(bytes) }
    }

    private suspend fun decode(bytes: ByteArray) {
        try {
            val doc = withContext(Dispatchers.Default) { BackupCodec.decode(bytes) }
            pendingDoc = doc
            _state.update {
                it.copy(busy = false, pendingImport = ImportPreview(doc.entries.size, doc.people.size, doc.trackers.size))
            }
        } catch (e: BackupFormatException) {
            pendingDoc = null
            _state.update { it.copy(busy = false, pendingImport = null, message = "${e.reason} Nothing was changed.") }
        }
    }

    /** Replaces everything with the pending file, in one transaction. */
    fun confirmImport() {
        val doc = pendingDoc ?: return
        pendingDoc = null
        _state.update { it.copy(busy = true, pendingImport = null, message = null) }
        viewModelScope.launch {
            when (val result = backup.replaceAll(doc)) {
                is DataResult.Success -> _state.update { it.copy(busy = false, imported = true) }
                is DataResult.Error -> _state.update {
                    it.copy(
                        busy = false,
                        message = "Import failed: ${result.throwable.rootMessage()}. Nothing was changed.",
                    )
                }
                DataResult.Loading -> Unit
            }
        }
    }

    fun cancelImport() {
        pendingDoc = null
        _state.update { it.copy(pendingImport = null) }
    }
}

private fun Throwable.rootMessage(): String {
    var t: Throwable = this
    while (t.cause != null && t.cause !== t) t = t.cause!!
    return t.message ?: "database error"
}

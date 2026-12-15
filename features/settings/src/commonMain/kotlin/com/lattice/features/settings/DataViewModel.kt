package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.PreparedImport
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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

/**
 * The counts an import confirmation shows: what the file holds, which replaces everything.
 * [photosRemoved] is how many photos the import deletes because the file brings none;
 * [photoCountUnknown] is set when the file has no photos and the current count could not be read.
 */
data class ImportPreview(
    val entries: Int,
    val people: Int,
    val trackers: Int,
    val photosRemoved: Int = 0,
    val photoCountUnknown: Boolean = false,
) {
    val question: String get() = "Replace everything with: $entries entries, $people people, $trackers trackers?"

    /** Shown when the file has no photos and some exist now; null otherwise. */
    val photoWarning: String?
        get() = if (photosRemoved > 0) {
            "This backup has no photos: your $photosRemoved ${if (photosRemoved == 1) "photo" else "photos"} will be removed."
        } else if (photoCountUnknown) {
            "This backup has no photos: your photos will be removed."
        } else {
            null
        }
}

/** "N photos couldn't be included" (singular for 1). */
internal fun photosLeftOutText(count: Int): String =
    "$count ${if (count == 1) "photo" else "photos"} couldn't be included"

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
    /** What the restart dialog says once [imported] is set ([IMPORT_COMPLETE_MESSAGE] or [IMPORT_PHOTOS_PENDING_MESSAGE]). */
    val importedMessage: String? = null,
    /** Set when start-up recovery left an import's photos unrestored ([PhotoRecoveryStatus]). */
    val photoRecoveryMessage: String? = null,
    /** A confirmed import is being written: the rows may be replaced at any moment (#28). */
    val committing: Boolean = false,
) {
    /**
     * Back stays on the screen while an import is written and after it: leaving would cancel the
     * import with its rows maybe replaced and no restart, so stale state could save over them.
     */
    val holdsBack: Boolean get() = committing || imported
}

/** The restart dialog after an import whose photos are in place. */
const val IMPORT_COMPLETE_MESSAGE = "Import complete"

/** The restart dialog's text under the [IMPORT_COMPLETE_MESSAGE] title when the photos are still pending. */
const val IMPORT_PHOTOS_PENDING_DETAIL = "Some photos are still being restored; Lattice will try again when it restarts."

/** The restart dialog after an import whose rows were replaced but whose photo swap is still pending. */
const val IMPORT_PHOTOS_PENDING_MESSAGE = "$IMPORT_COMPLETE_MESSAGE. $IMPORT_PHOTOS_PENDING_DETAIL"

/** Shown while an import's photos could not be put in place by start-up recovery. */
const val PHOTO_RECOVERY_PENDING_MESSAGE = "Some photos are still being restored. Restart Lattice to try again."

/** Shown when the worker cleared an unusable backup folder. */
const val BACKUP_FOLDER_LOST_MESSAGE = "Backup folder no longer available \u2014 choose it again"

/** The "Automatic backup folder" section: the folder, the last success, and what went wrong. */
data class AutoBackupUiState(
    val folderUri: String? = null,
    val lastBackup: Instant? = null,
    /** [lastBackup] as `yyyy-MM-dd HH:mm` in the clock's zone. */
    val lastBackupText: String? = null,
    val folderLost: Boolean = false,
    /** How many photos the last automatic backup left out. */
    val photosLeftOut: Int = 0,
    val error: String? = null,
    /** The settings could not be read: the section shows a message and Retry, not the folder buttons. */
    val loadError: Boolean = false,
    /** Set while automatic backup is on but nothing has succeeded for over [STALE_BACKUP_AFTER]. */
    val stoppedMessage: String? = null,
) {
    /** Set only while the folder is off because it was lost, not because the user cleared it. */
    val leftOutMessage: String? get() = if (photosLeftOut > 0) photosLeftOutText(photosLeftOut) else null

    val lostMessage: String? get() = if (folderLost && folderUri == null) BACKUP_FOLDER_LOST_MESSAGE else null
}

/** Export and import of the whole journal, and the automatic backup folder. */
@OptIn(ExperimentalCoroutinesApi::class)
class DataViewModel(
    private val transfer: BackupTransfer,
    private val journal: JournalRepository,
    private val clock: AppClock,
    private val autoBackupSettings: AutoBackupSettings,
    private val photoRecovery: PhotoRecoveryStatus,
) : ViewModel() {
    private val autoBackupError = MutableStateFlow<String?>(null)
    // Each Retry re-subscribes to the settings.
    private val autoBackupAttempt = MutableStateFlow(0)

    private data class StoredBackup(
        val folder: String?,
        val last: Instant?,
        val lost: Boolean,
        val leftOut: Int,
        val setAt: Instant? = null,
        val failure: Instant? = null,
    )

    /** The stored settings; null when they could not be read (never defaults: those would read as "off"). */
    private val storedBackup: Flow<StoredBackup?> = autoBackupAttempt.flatMapLatest {
        combine(
            autoBackupSettings.folderUri,
            autoBackupSettings.lastBackup,
            autoBackupSettings.folderLost,
            autoBackupSettings.lastPhotosLeftOut,
        ) { folder, last, lost, leftOut ->
            StoredBackup(folder, last, lost, leftOut)
        }.combine(
            combine(autoBackupSettings.folderSetAt, autoBackupSettings.lastFailure) { setAt, failure -> setAt to failure },
        ) { stored, (setAt, failure) ->
            stored.copy(setAt = setAt, failure = failure) as StoredBackup?
        }.catch { e ->
            if (e is CancellationException) throw e
            emit(null)
        }
    }

    /** Bumped on resume: the stopped message depends on the time, which passes without a settings change. */
    private val healthCheck = MutableStateFlow(0)

    val autoBackup: StateFlow<AutoBackupUiState> = combine(storedBackup, autoBackupError, healthCheck) { stored, error, _ ->
        if (stored == null) {
            AutoBackupUiState(error = error, loadError = true)
        } else {
            AutoBackupUiState(
                stored.folder,
                stored.last,
                stored.last?.let(::formatInstant),
                stored.lost,
                stored.leftOut,
                error,
                stoppedMessage = stoppedMessage(stored),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AutoBackupUiState())

    /** Works out again whether automatic backup has stopped, for the time now. */
    fun recheckBackupHealth() {
        healthCheck.update { it + 1 }
    }

    /** Reads the automatic backup settings again after [AutoBackupUiState.loadError]. */
    fun retryAutoBackupLoad() {
        autoBackupAttempt.update { it + 1 }
    }

    /** Null unless [backupStopped]; then when the last backup was, and the last failed try if it came after it. */
    private fun stoppedMessage(stored: StoredBackup): String? {
        if (!backupStopped(stored.folder, stored.last, stored.setAt, clock.now())) return null
        val head = stored.last?.let { "Automatic backups have stopped. Last backup: ${formatInstant(it)}." }
            ?: "No automatic backup yet."
        val failure = stored.failure?.takeIf { f -> stored.last == null || f > stored.last }
            ?: return head
        return "$head The last try failed on ${failure.toLocalDateTime(clock.timeZone()).date}."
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

    init {
        refreshPhotoRecovery()
    }

    /**
     * Asks again whether an import's photos are still unrestored ([PhotoRecoveryStatus]); the Data
     * screen calls it each time it resumes. Says so instead of letting the restart after "import
     * complete" look like a full success, and clears the note once the photos are in place.
     */
    fun refreshPhotoRecovery() {
        viewModelScope.launch {
            val pending = try {
                photoRecovery.pending()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            _state.update { it.copy(photoRecoveryMessage = if (pending) PHOTO_RECOVERY_PENDING_MESSAGE else null) }
        }
    }

    /** The staged import behind [DataUiState.pendingImport]; discarded unless it is committed. */
    private var pending: PreparedImport? = null

    /** `lattice-export-<yyyy-MM-dd>.zip`, dated by [AppClock.today]. */
    fun exportFileName(): String = "lattice-export-${clock.today()}.zip"

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    /**
     * Streams the export into the chosen file: [write] opens it and runs the block with its sink.
     * Photos that could not be read are left out and reported.
     */
    fun export(write: suspend (suspend (BackupSink) -> Unit) -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val message = try {
                var leftOut = 0
                write { sink ->
                    when (val result = transfer.export(sink)) {
                        is DataResult.Success -> leftOut = result.data.photosLeftOut
                        is DataResult.Error -> throw result.throwable
                        DataResult.Loading -> Unit
                    }
                }
                if (leftOut > 0) "Export saved. ${photosLeftOutText(leftOut)}." else "Export saved."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Export failed: ${e.rootMessage("unknown error")}. Nothing was written."
            }
            _state.update { it.copy(busy = false, message = message) }
        }
    }

    /**
     * Reads and checks the picked file ([read] opens it and runs the block with its source),
     * staging any photos. A refused file sets [DataUiState.message] to the reason and changes
     * nothing; a good one sets [DataUiState.pendingImport] and waits for [confirmImport].
     */
    fun importFrom(read: suspend (suspend (BackupSource) -> Unit) -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val previous = pending
            pending = null
            if (previous != null) discardQuietly(previous)
            var result: DataResult<PreparedImport>? = null
            try {
                read { source -> result = transfer.prepareImport(source) }
            } catch (e: CancellationException) {
                discardStaged(result)
                throw e
            } catch (e: Exception) {
                // The file was staged but closing or reading it failed afterwards: nothing may keep it.
                discardStaged(result)
                _state.update { it.copy(busy = false, message = "Could not read the file: ${e.message ?: "unknown error"}. Nothing was changed.") }
                return@launch
            }
            when (val r = result) {
                is DataResult.Success -> {
                    val prepared = r.data
                    pending = prepared
                    var removed = 0
                    var unknown = false
                    if (prepared.photoCount == 0) {
                        val count = try {
                            journal.photoCount()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            DataResult.Error(e)
                        }
                        when (count) {
                            is DataResult.Success -> removed = count.data
                            else -> unknown = true
                        }
                    }
                    val doc = prepared.document
                    _state.update {
                        it.copy(
                            busy = false,
                            pendingImport = ImportPreview(doc.entries.size, doc.people.size, doc.trackers.size, removed, unknown),
                        )
                    }
                }
                is DataResult.Error -> {
                    val e = r.throwable
                    val text = if (e is BackupFormatException) e.reason else "Could not read the file: ${e.rootMessage()}."
                    _state.update { it.copy(busy = false, pendingImport = null, message = "$text Nothing was changed.") }
                }
                else -> _state.update { it.copy(busy = false, message = "Could not read the file. Nothing was changed.") }
            }
        }
    }

    /** Deletes what a successful [BackupTransfer.prepareImport] staged, even if the caller is being cancelled. */
    private suspend fun discardStaged(result: DataResult<PreparedImport>?) {
        val prepared = (result as? DataResult.Success)?.data ?: return
        if (pending === prepared) pending = null
        discardQuietly(prepared)
    }

    /**
     * Discards [prepared] even if the caller is being cancelled, and never throws: a staging folder
     * that cannot be deleted is left for the sweep, and the screen must not stay busy because of it.
     */
    private suspend fun discardQuietly(prepared: PreparedImport) {
        withContext(NonCancellable) {
            try {
                transfer.discard(prepared)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Left for the sweep; nothing about the import is shown or logged.
            }
        }
    }

    /** Replaces everything with the pending file; its photos swap in with the rows. */
    fun confirmImport() {
        val prepared = pending ?: return
        pending = null
        _state.update { it.copy(busy = true, committing = true, pendingImport = null, message = null) }
        viewModelScope.launch {
            // From here the transfer owns the staging: a failed commit cleans up after itself.
            when (val result = transfer.commitImport(prepared)) {
                is DataResult.Success -> {
                    // The rows are replaced; the photos may still wait for start-up recovery.
                    val photosPending = try {
                        photoRecovery.pending()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        false
                    }
                    val message = if (photosPending) IMPORT_PHOTOS_PENDING_MESSAGE else IMPORT_COMPLETE_MESSAGE
                    _state.update { it.copy(busy = false, committing = false, imported = true, importedMessage = message) }
                }
                is DataResult.Error -> _state.update {
                    it.copy(
                        busy = false,
                        committing = false,
                        message = "Import failed: ${result.throwable.rootMessage()}. Nothing was changed.",
                    )
                }
                DataResult.Loading -> Unit
            }
        }
    }

    /** Drops the pending import and deletes what it staged, even if the screen goes away meanwhile. */
    fun cancelImport() {
        val prepared = pending
        pending = null
        _state.update { it.copy(pendingImport = null) }
        if (prepared != null) viewModelScope.launch { discardQuietly(prepared) }
    }

    @OptIn(DelicateCoroutinesApi::class)
    override fun onCleared() {
        // viewModelScope is already cancelled: a staged, never-committed import must still be deleted.
        pending?.let { prepared ->
            pending = null
            GlobalScope.launch(Dispatchers.Default) { discardQuietly(prepared) }
        }
    }
}

/** The deepest cause's message: wrappers such as `AppError.Unexpected` carry none of their own. */
private fun Throwable.rootMessage(fallback: String = "database error"): String {
    var t: Throwable = this
    while (t.cause != null && t.cause !== t) t = t.cause!!
    return t.message ?: fallback
}

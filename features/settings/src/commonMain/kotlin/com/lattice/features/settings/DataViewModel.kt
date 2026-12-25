package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.PreparedImport
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.findCause
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiPlural
import com.lattice.core.ui.text.uiText
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.data_backup_last_try
import com.lattice.features.settings.resources.data_backup_failed_since
import com.lattice.features.settings.resources.data_last_backup
import com.lattice.features.settings.resources.data_last_backup_none
import com.lattice.features.settings.resources.settings_two_parts
import com.lattice.features.settings.resources.data_database_error
import com.lattice.features.settings.resources.data_unknown_error
import com.lattice.features.settings.resources.data_backup_none_yet
import com.lattice.features.settings.resources.data_backup_stopped
import com.lattice.features.settings.resources.data_entries_count
import com.lattice.features.settings.resources.data_export_failed
import com.lattice.features.settings.resources.data_export_saved
import com.lattice.features.settings.resources.data_export_saved_left_out
import com.lattice.features.settings.resources.data_folder_failed
import com.lattice.features.settings.resources.data_folder_lost
import com.lattice.features.settings.resources.data_import_failed
import com.lattice.features.settings.resources.data_people_count
import com.lattice.features.settings.resources.data_photo_recovery_pending
import com.lattice.features.settings.resources.data_people_photos_removed
import com.lattice.features.settings.resources.data_people_photos_removed_unknown
import com.lattice.features.settings.resources.data_photos_left_out
import com.lattice.features.settings.resources.data_photos_removed
import com.lattice.features.settings.resources.data_photos_removed_unknown
import com.lattice.features.settings.resources.data_read_failed
import com.lattice.features.settings.resources.data_read_failed_reason
import com.lattice.features.settings.resources.data_refused
import com.lattice.features.settings.resources.data_replace_question
import com.lattice.features.settings.resources.data_trackers_count
import com.lattice.features.settings.text.reasonText
import com.lattice.features.settings.text.text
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
 * [peoplePhotosRemoved] is how many people's photos the import deletes because the file has photos
 * but none of people (every version 1 file); [peoplePhotosCountUnknown] is set when that count
 * could not be read.
 */
data class ImportPreview(
    val entries: Int,
    val people: Int,
    val trackers: Int,
    val photosRemoved: Int = 0,
    val photoCountUnknown: Boolean = false,
    val peoplePhotosRemoved: Int = 0,
    val peoplePhotosCountUnknown: Boolean = false,
) {
    val question: UiText
        get() = uiText(
            Res.string.data_replace_question,
            uiPlural(Res.plurals.data_entries_count, entries, entries),
            uiPlural(Res.plurals.data_people_count, people, people),
            uiPlural(Res.plurals.data_trackers_count, trackers, trackers),
        )

    /**
     * Shown when the file has no photos and some exist now, or when it has photos but none of
     * people and people have some now; null otherwise. The two cases never hold together.
     */
    val photoWarning: UiText?
        get() = if (photosRemoved > 0) {
            uiPlural(Res.plurals.data_photos_removed, photosRemoved, photosRemoved)
        } else if (photoCountUnknown) {
            uiText(Res.string.data_photos_removed_unknown)
        } else if (peoplePhotosRemoved > 0) {
            uiPlural(Res.plurals.data_people_photos_removed, peoplePhotosRemoved, peoplePhotosRemoved)
        } else if (peoplePhotosCountUnknown) {
            uiText(Res.string.data_people_photos_removed_unknown)
        } else {
            null
        }
}

private fun exported(text: UiText, kind: StatusKind) = DataMessage(text, DataCard.Export, kind)

/** Every import outcome that reaches a message is a problem: a success restarts instead. */
private fun importProblem(text: UiText) = DataMessage(text, DataCard.Import, StatusKind.Problem)

/** "N photos couldn't be included". */
internal fun photosLeftOutText(count: Int): UiText = uiPlural(Res.plurals.data_photos_left_out, count, count)

/** The Data screen's cards whose action can run and report (#171). */
enum class DataCard { Export, Import }

/** An outcome to show: its [text], the [card] it came from (it shows there), and its [kind]. */
data class DataMessage(val text: UiText, val card: DataCard, val kind: StatusKind)

/**
 * [message] is the last outcome to show (export done or failed, a refused file, a failed import).
 * [working] is the card whose action is running (export, or reading or writing an import).
 * [pendingImport] is set while a decoded file waits for confirmation. [imported] turns true once
 * the database has been replaced; the app must then restart (see DataScreen).
 */
data class DataUiState(
    val working: DataCard? = null,
    val message: DataMessage? = null,
    val pendingImport: ImportPreview? = null,
    val imported: Boolean = false,
    /** Once [imported] is set: the rows are replaced but the photos still wait for start-up recovery. */
    val importPhotosPending: Boolean = false,
    /** Set when start-up recovery left an import's photos unrestored ([PhotoRecoveryStatus]). */
    val photoRecoveryMessage: UiText? = null,
    /** A confirmed import is being written: the rows may be replaced at any moment (#28). */
    val committing: Boolean = false,
) {
    /**
     * Back stays on the screen while an import is written and after it: leaving would cancel the
     * import with its rows maybe replaced and no restart, so stale state could save over them.
     */
    val holdsBack: Boolean get() = committing || imported

    /** An export or an import is running: the file actions are disabled. */
    val busy: Boolean get() = working != null
}

/** The "Automatic backup folder" section: the folder, the last success, and what went wrong. */
data class AutoBackupUiState(
    val folderUri: String? = null,
    val lastBackup: Instant? = null,
    /** [lastBackup] as `yyyy-MM-dd HH:mm` in the clock's zone. */
    val lastBackupText: String? = null,
    val folderLost: Boolean = false,
    /** How many photos the last automatic backup left out. */
    val photosLeftOut: Int = 0,
    val error: UiText? = null,
    /** The settings could not be read: the section shows a message and Retry, not the folder buttons. */
    val loadError: Boolean = false,
    /** Set while automatic backup is on but nothing has succeeded for over [STALE_BACKUP_AFTER]. */
    val stoppedMessage: UiText? = null,
    /**
     * The last try that gave up, when it came after [lastBackup] (or none has succeeded) and backups
     * haven't stopped: [stoppedMessage] already names it then (#171).
     */
    val recentFailure: Instant? = null,
    /** [recentFailure]'s day, as the stopped message writes it (`yyyy-MM-dd`, the clock's zone). */
    val recentFailureText: String? = null,
) {
    val leftOutMessage: UiText? get() = if (photosLeftOut > 0) photosLeftOutText(photosLeftOut) else null

    /** Set only while the folder is off because it was lost, not because the user cleared it. */
    val lostMessage: UiText? get() = if (folderLost && folderUri == null) uiText(Res.string.data_folder_lost) else null

    /**
     * The section's state line (#171), the first that applies, in the Settings home's order: a lost
     * folder, stopped, a recent failure, photos left out, the last backup, none yet. Null with no
     * folder or while the settings can't be read.
     */
    val status: AutoBackupStatus?
        get() {
            if (loadError) return null
            lostMessage?.let { return AutoBackupStatus(StatusKind.Problem, it) }
            stoppedMessage?.let { return AutoBackupStatus(StatusKind.Problem, it) }
            if (folderUri == null) return null
            val last = lastBackupText?.let(UiText::Raw) ?: uiText(Res.string.data_last_backup_none)
            if (recentFailureText != null) {
                return AutoBackupStatus(StatusKind.Attention, uiText(Res.string.data_backup_failed_since, last, recentFailureText))
            }
            val lastLine = uiText(Res.string.data_last_backup, last)
            if (lastBackupText == null) return AutoBackupStatus(null, lastLine)
            leftOutMessage?.let { return AutoBackupStatus(StatusKind.Attention, uiText(Res.string.settings_two_parts, lastLine, it)) }
            return AutoBackupStatus(StatusKind.Good, lastLine)
        }
}

/** The automatic backup's state line: [kind] null is a plain, muted line. */
data class AutoBackupStatus(val kind: StatusKind?, val text: UiText)

/** Export and import of the whole journal, and the automatic backup folder. */
@OptIn(ExperimentalCoroutinesApi::class)
class DataViewModel(
    private val transfer: BackupTransfer,
    private val journal: JournalRepository,
    private val personPhotos: PersonPhotoRepository,
    private val clock: AppClock,
    private val autoBackupSettings: AutoBackupSettings,
    private val photoRecovery: PhotoRecoveryStatus,
) : ViewModel() {
    private val autoBackupError = MutableStateFlow<UiText?>(null)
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
            // One reading of the clock for both checks: two could fall either side of the cutoff,
            // and then neither the stopped message nor the recent failure would show (CodeRabbit, #184).
            val now = clock.now()
            AutoBackupUiState(
                stored.folder,
                stored.last,
                stored.last?.let(::formatInstant),
                stored.lost,
                stored.leftOut,
                error,
                stoppedMessage = stoppedMessage(stored, now),
            ).let { state ->
                val recent = recentFailure(stored, now)
                state.copy(recentFailure = recent, recentFailureText = recent?.let(::formatDay))
            }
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
    private fun stoppedMessage(stored: StoredBackup, now: Instant): UiText? {
        if (!backupStopped(stored.folder, stored.last, stored.setAt, now)) return null
        val head = stored.last?.let { uiText(Res.string.data_backup_stopped, formatInstant(it)) }
            ?: uiText(Res.string.data_backup_none_yet)
        val failure = stored.failure?.takeIf { f -> stored.last == null || f > stored.last }
            ?: return head
        return uiText(Res.string.data_backup_last_try, head, formatDay(failure))
    }

    /** The last failed try when it came after the last success and backups haven't stopped; else null. */
    private fun recentFailure(stored: StoredBackup, now: Instant): Instant? {
        val failure = stored.failure?.takeIf { f -> stored.last == null || f > stored.last } ?: return null
        return if (backupStopped(stored.folder, stored.last, stored.setAt, now)) null else failure
    }

    private fun formatDay(instant: Instant): String = instant.toLocalDateTime(clock.timeZone()).date.toString()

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
                autoBackupError.value = uiText(Res.string.data_folder_failed, (e.message?.let(UiText::Raw) ?: uiText(Res.string.data_unknown_error)))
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
            _state.update { it.copy(photoRecoveryMessage = if (pending) uiText(Res.string.data_photo_recovery_pending) else null) }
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
        _state.update { it.copy(working = DataCard.Export, message = null) }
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
                if (leftOut > 0) {
                    exported(uiText(Res.string.data_export_saved_left_out, photosLeftOutText(leftOut)), StatusKind.Attention)
                } else {
                    exported(uiText(Res.string.data_export_saved), StatusKind.Good)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                exported(uiText(Res.string.data_export_failed, e.reasonText(uiText(Res.string.data_unknown_error))), StatusKind.Problem)
            }
            _state.update { it.copy(working = null, message = message) }
        }
    }

    /**
     * Reads and checks the picked file ([read] opens it and runs the block with its source),
     * staging any photos. A refused file sets [DataUiState.message] to the reason and changes
     * nothing; a good one sets [DataUiState.pendingImport] and waits for [confirmImport].
     */
    fun importFrom(read: suspend (suspend (BackupSource) -> Unit) -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(working = DataCard.Import, message = null) }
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
                _state.update { it.copy(working = null, message = importProblem(uiText(Res.string.data_read_failed_reason, (e.message?.let(UiText::Raw) ?: uiText(Res.string.data_unknown_error))))) }
                return@launch
            }
            when (val r = result) {
                is DataResult.Success -> {
                    val prepared = r.data
                    pending = prepared
                    var removed = 0
                    var unknown = false
                    var peopleRemoved = 0
                    var peopleUnknown = false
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
                    } else if (prepared.document.personPhotos.isEmpty()) {
                        // Photos, but none of people's: what people have now would go unsaid.
                        val count = try {
                            personPhotos.count()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            DataResult.Error(e)
                        }
                        when (count) {
                            is DataResult.Success -> peopleRemoved = count.data
                            else -> peopleUnknown = true
                        }
                    }
                    val doc = prepared.document
                    _state.update {
                        it.copy(
                            working = null,
                            pendingImport = ImportPreview(doc.entries.size, doc.people.size, doc.trackers.size, removed, unknown, peopleRemoved, peopleUnknown),
                        )
                    }
                }
                is DataResult.Error -> {
                    val e = r.throwable
                    // Found wrapped too (#116): data_refused adds its own sentence, so it never ends "..".
                    val refused = e.findCause<BackupFormatException>()
                    val message = if (refused != null) {
                        uiText(Res.string.data_refused, refused.text())
                    } else {
                        uiText(Res.string.data_read_failed_reason, e.reasonText(uiText(Res.string.data_database_error)))
                    }
                    _state.update { it.copy(working = null, pendingImport = null, message = importProblem(message)) }
                }
                else -> _state.update { it.copy(working = null, message = importProblem(uiText(Res.string.data_read_failed))) }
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
        _state.update { it.copy(working = DataCard.Import, committing = true, pendingImport = null, message = null) }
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
                    _state.update { it.copy(working = null, committing = false, imported = true, importPhotosPending = photosPending) }
                }
                is DataResult.Error -> _state.update {
                    it.copy(
                        working = null,
                        committing = false,
                        message = importProblem(uiText(Res.string.data_import_failed, result.throwable.reasonText(uiText(Res.string.data_database_error)))),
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

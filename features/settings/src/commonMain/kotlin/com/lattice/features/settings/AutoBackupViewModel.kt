package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.time.AppClock
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.formatShortDate
import com.lattice.core.ui.text.uiPlural
import com.lattice.core.ui.text.uiText
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.data_backup_failed_since
import com.lattice.features.settings.resources.data_backup_last_try
import com.lattice.features.settings.resources.data_backup_none_yet
import com.lattice.features.settings.resources.data_backup_stopped
import com.lattice.features.settings.resources.data_encrypted
import com.lattice.features.settings.resources.data_folder_failed
import com.lattice.features.settings.resources.data_folder_lost
import com.lattice.features.settings.resources.data_last_backup
import com.lattice.features.settings.resources.data_last_backup_none
import com.lattice.features.settings.resources.data_readable_deleted
import com.lattice.features.settings.resources.data_readable_failed
import com.lattice.features.settings.resources.data_readable_left
import com.lattice.features.settings.resources.data_unknown_error
import com.lattice.features.settings.resources.settings_two_parts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

/** The "Automatic backup" card: the folder, how backups are doing, and what went wrong. */
data class AutoBackupUiState(
    val folderUri: String? = null,
    /** Null until the settings are read, and while they can't be. */
    val summary: BackupSummary? = null,
    val error: UiText? = null,
    /** The settings could not be read: the card shows a message and Retry, not the folder buttons. */
    val loadError: Boolean = false,
    /** The last backup is encrypted. */
    val encrypted: Boolean = false,
    /** How many older backups in the folder anyone can read, once the last one is encrypted. */
    val readable: Int = 0,
    /** Those are being deleted. */
    val deleting: Boolean = false,
    /** What came of that. */
    val deleted: AutoBackupStatus? = null,
    /** The day the status names its dates against. */
    val today: LocalDate = LocalDate(1970, 1, 1),
) {
    /** The card's state line (#171); null when backups are off or the settings aren't read. */
    val status: AutoBackupStatus?
        get() = when (summary) {
            null, BackupSummary.Off -> null

            BackupSummary.FolderLost -> AutoBackupStatus(StatusKind.Problem, uiText(Res.string.data_folder_lost))

            is BackupSummary.Stopped -> AutoBackupStatus(StatusKind.Problem, stoppedText(summary, today))

            is BackupSummary.LastTryFailed -> AutoBackupStatus(
                StatusKind.Attention,
                uiText(Res.string.data_backup_failed_since, lastText(summary.lastBackup, today), formatShortDate(summary.failure.date, today)),
            )

            is BackupSummary.PhotosLeftOut -> AutoBackupStatus(
                StatusKind.Attention,
                uiText(
                    Res.string.settings_two_parts,
                    uiText(Res.string.data_last_backup, lastText(summary.lastBackup, today)),
                    photosLeftOutText(summary.count),
                ),
            )

            is BackupSummary.Ok -> AutoBackupStatus(
                StatusKind.Good,
                uiText(Res.string.data_last_backup, lastText(summary.lastBackup, today)).let { last ->
                    if (encrypted) uiText(Res.string.settings_two_parts, last, uiText(Res.string.data_encrypted)) else last
                },
            )

            BackupSummary.FirstSoon -> AutoBackupStatus(null, uiText(Res.string.data_last_backup, lastText(null, today)))
        }
}

/** The automatic backup's state line: [kind] null is a plain, muted line. */
data class AutoBackupStatus(val kind: StatusKind?, val text: UiText)

/** When the last backup was, and the last failed try if it came after it. */
private fun stoppedText(stopped: BackupSummary.Stopped, today: LocalDate): UiText {
    val head = stopped.lastBackup?.let { uiText(Res.string.data_backup_stopped, UiText.DateTime(it, today)) }
        ?: uiText(Res.string.data_backup_none_yet)
    return stopped.failure?.let { uiText(Res.string.data_backup_last_try, head, formatShortDate(it.date, today)) } ?: head
}

private fun lastText(last: LocalDateTime?, today: LocalDate): UiText =
    last?.let { UiText.DateTime(it, today) } ?: uiText(Res.string.data_last_backup_none)

/** The backup page's automatic backup: its folder and how it is doing. */
@OptIn(ExperimentalCoroutinesApi::class)
class AutoBackupViewModel(
    private val settings: AutoBackupSettings,
    private val clock: AppClock,
) : ViewModel() {
    private val error = MutableStateFlow<UiText?>(null)

    /** Each Retry re-subscribes to the settings. */
    private val attempt = MutableStateFlow(0)

    /** The stored settings; null when they could not be read (never defaults: those would read as "off"). */
    private val stored: Flow<StoredAutoBackup?> = attempt.flatMapLatest {
        settings.stored().map<_, StoredAutoBackup?> { it }.catch { e ->
            if (e is CancellationException) throw e
            emit(null)
        }
    }

    /** Bumped on resume: whether backups have stopped depends on the time, which passes without a settings change. */
    private val healthCheck = MutableStateFlow(0)

    /** The older, readable backups in [folder]: how many, and what came of deleting them. */
    private data class Readable(
        val folder: String? = null,
        val count: Int = 0,
        val deleting: Boolean = false,
        val deleted: AutoBackupStatus? = null,
    )

    private val readable = MutableStateFlow(Readable())

    val state: StateFlow<AutoBackupUiState> = combine(stored, error, readable, healthCheck) { stored, error, readable, _ ->
        if (stored == null) {
            AutoBackupUiState(error = error, loadError = true)
        } else {
            // What was found in another folder says nothing about this one.
            val here = readable.takeIf { it.folder == stored.folderUri }
            AutoBackupUiState(
                stored.folderUri,
                backupSummary(stored, clock.now(), clock.timeZone()),
                error,
                encrypted = stored.encrypted,
                readable = here?.count ?: 0,
                deleting = readable.deleting,
                deleted = here?.deleted,
                today = clock.today(),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AutoBackupUiState())

    init {
        // Again after each backup, and each time the page comes back: files come and go in other apps too.
        viewModelScope.launch { combine(stored, healthCheck) { stored, _ -> stored?.folderUri }.collectLatest(::countReadable) }
    }

    private suspend fun countReadable(folder: String?) {
        readable.update { if (it.folder == folder) it else Readable(folder, deleting = it.deleting) }
        val count = try {
            folder?.let { settings.readableBackups(it) } ?: 0
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            0 // the folder can't be read: the card's status says so
        }
        readable.update { if (it.folder == folder) it.copy(count = count) else it }
    }

    /** Deletes the older backups in [folder] that anyone can read; asked about first, naming that folder. */
    fun deleteReadable(folder: String) {
        if (readable.value.deleting) return
        readable.update { it.copy(deleting = true, deleted = null) }
        viewModelScope.launch {
            val status = try {
                val done = settings.deleteReadableBackups(folder)
                if (done.left == 0) {
                    AutoBackupStatus(StatusKind.Good, uiPlural(Res.plurals.data_readable_deleted, done.deleted, done.deleted))
                } else {
                    AutoBackupStatus(StatusKind.Problem, uiPlural(Res.plurals.data_readable_left, done.left, done.left))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AutoBackupStatus(
                    StatusKind.Problem,
                    uiText(Res.string.data_readable_failed, e.message?.let(UiText::Raw) ?: uiText(Res.string.data_unknown_error)),
                )
            }
            if (readable.value.folder == folder) countReadable(folder)
            readable.update { it.copy(deleting = false, deleted = if (it.folder == folder) status else it.deleted) }
        }
    }

    /** Works out again whether automatic backup has stopped, for the time now. */
    fun recheckHealth() {
        healthCheck.update { it + 1 }
    }

    /** Reads the settings again after [AutoBackupUiState.loadError]. */
    fun retryLoad() {
        attempt.update { it + 1 }
    }

    /** Turns automatic backup on for the picked folder [treeUri]. */
    fun chooseFolder(treeUri: String) = setFolder(treeUri)

    /** Turns automatic backup off. */
    fun turnOff() = setFolder(null)

    private fun setFolder(uri: String?) {
        error.value = null
        viewModelScope.launch {
            try {
                settings.setFolder(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = uiText(Res.string.data_folder_failed, (e.message?.let(UiText::Raw) ?: uiText(Res.string.data_unknown_error)))
            }
        }
    }
}

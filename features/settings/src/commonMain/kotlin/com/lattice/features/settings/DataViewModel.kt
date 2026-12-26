package com.lattice.features.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.backup.BackupEncryption
import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupProblem
import com.lattice.core.data.backup.BackupSink
import com.lattice.core.data.backup.BackupSource
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.EncryptionState
import com.lattice.core.data.backup.ExportForm
import com.lattice.core.data.backup.PreparedImport
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.findCause
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.photos.PhotoMemory
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.formatShortDate
import com.lattice.core.ui.text.uiPlural
import com.lattice.core.ui.text.uiText
import com.lattice.features.settings.encryption.EncryptionResult
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.data_database_error
import com.lattice.features.settings.resources.data_entries_count
import com.lattice.features.settings.resources.data_entry_photos_removed
import com.lattice.features.settings.resources.data_entry_photos_removed_unknown
import com.lattice.features.settings.resources.data_export_failed
import com.lattice.features.settings.resources.data_export_saved
import com.lattice.features.settings.resources.data_export_saved_left_out
import com.lattice.features.settings.resources.data_import_failed
import com.lattice.features.settings.resources.data_people_count
import com.lattice.features.settings.resources.data_people_photos_removed
import com.lattice.features.settings.resources.data_people_photos_removed_unknown
import com.lattice.features.settings.resources.data_photo_recovery_pending
import com.lattice.features.settings.resources.data_photos_left_out
import com.lattice.features.settings.resources.data_photos_removed
import com.lattice.features.settings.resources.data_photos_removed_unknown
import com.lattice.features.settings.resources.data_read_failed
import com.lattice.features.settings.resources.data_read_failed_reason
import com.lattice.features.settings.resources.data_refused
import com.lattice.features.settings.resources.data_replace_question
import com.lattice.features.settings.resources.data_share_failed
import com.lattice.features.settings.resources.data_trackers_count
import com.lattice.features.settings.resources.data_unknown_error
import com.lattice.features.settings.resources.encryption_off_failed
import com.lattice.features.settings.resources.encryption_result_changed
import com.lattice.features.settings.resources.encryption_result_checked
import com.lattice.features.settings.resources.encryption_result_new_code
import com.lattice.features.settings.resources.encryption_result_off
import com.lattice.features.settings.text.reasonText
import com.lattice.features.settings.text.text
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.daysUntil
import kotlinx.datetime.toLocalDateTime

/** Which photos a file lacks altogether, so an import would remove what is here now. */
enum class PhotoLoss {
    /** The file has no photos at all. */
    ALL,

    /** It has entries' photos but none of people (every format 1 file with photos). */
    PEOPLE,

    /** It has people's photos but none from entries. */
    ENTRIES,
}

/**
 * The counts an import confirmation shows: what the file holds, which replaces everything.
 * [photoLoss] is the kind of photo the import would remove because the file has none of it (null
 * when there is nothing to lose), and [photosRemoved] how many (null when they could not be counted).
 */
data class ImportPreview(
    val entries: Int,
    val people: Int,
    val trackers: Int,
    val photoLoss: PhotoLoss? = null,
    val photosRemoved: Int? = 0,
) {
    val question: UiText
        get() = uiText(
            Res.string.data_replace_question,
            uiPlural(Res.plurals.data_entries_count, entries, entries),
            uiPlural(Res.plurals.data_people_count, people, people),
            uiPlural(Res.plurals.data_trackers_count, trackers, trackers),
        )

    /** Shown when the import would remove photos the file has none of; null when there are none to lose. */
    val photoWarning: UiText?
        get() {
            val n = photosRemoved
            return when (photoLoss) {
                PhotoLoss.ALL -> if (n == null) uiText(Res.string.data_photos_removed_unknown) else uiPlural(Res.plurals.data_photos_removed, n, n)

                PhotoLoss.PEOPLE -> if (n ==
                    null
                ) {
                    uiText(Res.string.data_people_photos_removed_unknown)
                } else {
                    uiPlural(Res.plurals.data_people_photos_removed, n, n)
                }

                PhotoLoss.ENTRIES -> if (n ==
                    null
                ) {
                    uiText(Res.string.data_entry_photos_removed_unknown)
                } else {
                    uiPlural(Res.plurals.data_entry_photos_removed, n, n)
                }

                null -> null
            }
        }
}

private fun exported(text: UiText, kind: StatusKind) = DataMessage(text, DataCard.Export, kind)

/** Every import outcome that reaches a message is a problem: a success restarts instead. */
private fun importProblem(text: UiText) = DataMessage(text, DataCard.Import, StatusKind.Problem)

/** "N photos couldn't be included". */
internal fun photosLeftOutText(count: Int): UiText = uiPlural(Res.plurals.data_photos_left_out, count, count)

/** The Data screen's cards whose action can run and report (#171). */
enum class DataCard { Export, Import, Encryption }

/** What the encryption card says (#195). The dates are worded. */
sealed interface EncryptionCard {
    data object Off : EncryptionCard

    /** [overdue]: whether the password still works was last seen long ago ([CHECK_AGAIN_AFTER]). */
    data class On(val since: String, val checked: String, val overdue: Boolean) : EncryptionCard

    data object Unreadable : EncryptionCard
}

/** How long a password may go unchecked before the encryption card says so. */
val CHECK_AGAIN_AFTER: Duration = 180.days

/** Asking for the password of the encrypted backup that was picked. [secret] is held only here, never in a saved state. */
data class UnlockUiState(val secret: String = "", val problem: UiText? = null) {
    override fun toString() = "UnlockUiState"
}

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
    /** Null until it is read. */
    val encryption: EncryptionCard? = null,
    /** Set while an encrypted backup waits for its password. */
    val unlock: UnlockUiState? = null,
    /** Encryption was just set up, with or without a folder for a daily backup: said once, in a dialog. */
    val turnedOn: EncryptionResult? = null,
    /** Once [imported] is set: this phone took over the backup's password and code. */
    val importTurnedEncryptionOn: Boolean = false,
    /** What Android carries: a backup that came from another phone, and those made here (#195). */
    val phone: PhoneBackupState? = null,
    /** The day of the one that arrived, or else of the last one made here, worded. */
    val phoneDay: String? = null,
    /** None was made for longer than [STALE_BACKUP_AFTER], though backups are encrypted. */
    val phoneStopped: Boolean = false,
) {
    /**
     * Back stays on the screen while an import is written and after it: leaving would cancel the
     * import with its rows maybe replaced and no restart, so stale state could save over them.
     */
    val holdsBack: Boolean get() = committing || imported

    /** An export or an import is running: the file actions are disabled. */
    val busy: Boolean get() = working != null
}

/** An export that was asked for: its [fileName] says whether it is to be [encrypted]. */
class NewExport(val form: ExportForm, val encrypted: Boolean, val fileName: String)

/** Encryption was turned on or off between naming a file and writing it. */
internal class EncryptionChangedException : Exception("The encryption setting changed")

/** Opens the picked file and runs the block with its source; can be called again. */
private typealias ReadFile = suspend (suspend (BackupSource) -> Unit) -> Unit

/** Export and import of the whole journal, and whether they are encrypted. Automatic backup is [AutoBackupViewModel]'s. */
class DataViewModel(
    private val transfer: BackupTransfer,
    private val journal: JournalRepository,
    private val personPhotos: PersonPhotoRepository,
    private val clock: AppClock,
    private val photoRecovery: PhotoRecoveryStatus,
    private val encryption: BackupEncryption,
    private val photos: PhotoMemory,
    /** Null where the platform carries no backups by itself. */
    private val phoneBackup: PhoneBackup? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(DataUiState())
    val state: StateFlow<DataUiState> = _state.asStateFlow()

    /** Bumped on resume: "today" and "it's been a while" depend on the time, which passes without a change. */
    private val again = MutableStateFlow(0)

    init {
        refreshPhotoRecovery()
        viewModelScope.launch {
            combine(encryption.state, again) { state, _ -> state.card() }.collect { card -> _state.update { it.copy(encryption = card) } }
        }
        if (phoneBackup != null) {
            viewModelScope.launch {
                combine(phoneBackup.state, encryption.state, again) { phone, encrypted, _ -> phone to encrypted }.collect { (phone, encrypted) ->
                    val day = (phone?.arrived ?: phone?.made)?.day?.let { formatShortDate(it, clock.today()) }
                    _state.update { it.copy(phone = phone, phoneDay = day, phoneStopped = phone != null && stopped(phone, encrypted)) }
                }
            }
        }
    }

    /** A copy whose day isn't known is given the benefit of the doubt: the next one has it again. */
    private fun stopped(phone: PhoneBackupState, encrypted: EncryptionState): Boolean {
        if (encrypted !is EncryptionState.On || phone.asks) return false
        val made = phone.made
        val last = if (made == null) encrypted.since.toLocalDateTime(clock.timeZone()).date else made.day
        return last != null && last.daysUntil(clock.today()) > STALE_BACKUP_AFTER.inWholeDays
    }

    private fun EncryptionState.card(): EncryptionCard = when (this) {
        EncryptionState.Off -> EncryptionCard.Off
        is EncryptionState.On -> EncryptionCard.On(day(since), day(checkedAt), overdue = clock.now() - checkedAt > CHECK_AGAIN_AFTER)
        EncryptionState.Unreadable -> EncryptionCard.Unreadable
    }

    private fun day(at: Instant): String = formatShortDate(at.toLocalDateTime(clock.timeZone()).date, clock.today())

    fun refreshEncryption() {
        again.update { it + 1 }
        viewModelScope.launch { quietly { phoneBackup?.refresh() } }
    }

    /** For what only informs, or is tried again by itself: a failure is not worth a message. */
    private suspend fun quietly(work: suspend () -> Unit) {
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Ignored on purpose.
        }
    }

    /** What the encryption pages came to. */
    fun encryptionDone(result: EncryptionResult) {
        val text = when (result) {
            EncryptionResult.TURNED_ON, EncryptionResult.TURNED_ON_NO_FOLDER, EncryptionResult.TURNED_ON_BACKUP_LATER -> {
                _state.update { it.copy(turnedOn = result, message = null) }
                return
            }

            EncryptionResult.NEW_CODE -> Res.string.encryption_result_new_code

            EncryptionResult.PASSWORD_CHANGED -> Res.string.encryption_result_changed

            EncryptionResult.CHECKED -> Res.string.encryption_result_checked
        }
        _state.update { it.copy(message = DataMessage(uiText(text), DataCard.Encryption, StatusKind.Good)) }
    }

    fun clearTurnedOn() {
        _state.update { it.copy(turnedOn = null) }
    }

    fun turnOffEncryption() {
        viewModelScope.launch {
            val message = when (val done = encryption.turnOff()) {
                is DataResult.Success -> DataMessage(uiText(Res.string.encryption_result_off), DataCard.Encryption, StatusKind.Attention)

                is DataResult.Error -> DataMessage(
                    uiText(Res.string.encryption_off_failed, done.throwable.reasonText(uiText(Res.string.data_unknown_error))),
                    DataCard.Encryption,
                    StatusKind.Problem,
                )

                DataResult.Loading -> return@launch
            }
            _state.update { it.copy(message = message) }
        }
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

    /** The export to ask a place for: `lattice-export-<yyyy-MM-dd>.zip`, dated by [AppClock.today], or `…-encrypted.zip`. */
    fun newExport(form: ExportForm): NewExport {
        val encrypted = form == ExportForm.AS_SET && _state.value.encryption != EncryptionCard.Off
        return NewExport(form, encrypted, "lattice-export-${clock.today()}${if (encrypted) "-encrypted" else ""}.zip")
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    /**
     * Streams the export into the chosen file: [write] opens it and runs the block with its sink.
     * Photos that could not be read are left out and reported.
     */
    fun export(export: NewExport = newExport(ExportForm.AS_SET), write: suspend (suspend (BackupSink) -> Unit) -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(working = DataCard.Export, message = null) }
        viewModelScope.launch {
            val message = try {
                var leftOut = 0
                write { sink ->
                    leftOut = write(export, sink)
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

    /** Writes [export] and returns how many photos it left out. Throws if it is not what its name says. */
    private suspend fun write(export: NewExport, sink: BackupSink): Int = when (val result = transfer.export(export.form, sink = sink)) {
        is DataResult.Success -> {
            // Turned on or off while the place was being picked: a file whose name is wrong is not kept.
            if (result.data.encrypted != export.encrypted) throw EncryptionChangedException()
            result.data.photosLeftOut
        }

        is DataResult.Error -> throw result.throwable

        DataResult.Loading -> error("An export never ends as Loading")
    }

    /** Makes an encrypted backup and hands it to [share]. Never a readable one: the file passes through other apps. */
    fun shareBackup(share: ShareFile) {
        val export = newExport(ExportForm.AS_SET)
        if (_state.value.busy || !export.encrypted) return
        _state.update { it.copy(working = DataCard.Encryption, message = null) }
        viewModelScope.launch {
            val message = try {
                var leftOut = 0
                share(export.fileName) { sink -> leftOut = write(export, sink) }
                // Where it goes is up to the owner and the other app: only what is missing is said here.
                if (leftOut > 0) DataMessage(photosLeftOutText(leftOut), DataCard.Encryption, StatusKind.Attention) else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DataMessage(
                    uiText(Res.string.data_share_failed, e.reasonText(uiText(Res.string.data_unknown_error))),
                    DataCard.Encryption,
                    StatusKind.Problem,
                )
            }
            _state.update { it.copy(working = null, message = message) }
        }
    }

    /** The encrypted file that waits for its password; opened anew for each try. */
    private var locked: ReadFile? = null

    /** The import being read, which leaving the password page stops. */
    private var reading: Job? = null

    /**
     * Reads and checks the picked file ([read] opens it and runs the block with its source),
     * staging any photos. A refused file sets [DataUiState.message] to the reason and changes
     * nothing; a good one sets [DataUiState.pendingImport] and waits for [confirmImport]. An
     * encrypted one sets [DataUiState.unlock] and waits for [unlock].
     */
    fun importFrom(read: ReadFile) {
        if (_state.value.busy) return
        restoresArrived = false
        importFrom(read, secret = null)
    }

    /** The same with the backup that came from another phone. */
    fun openArrived() {
        val phone = phoneBackup ?: return
        if (_state.value.busy) return
        restoresArrived = true
        importFrom(phone::read, secret = null)
    }

    /** The import under way is of the backup that arrived: once it is in, nothing waits any more. */
    private var restoresArrived = false

    fun onUnlockSecret(text: String) {
        _state.update { if (it.busy || it.unlock == null) it else it.copy(unlock = UnlockUiState(text)) }
    }

    /** Tries what was typed on the encrypted file. */
    fun unlock() {
        val read = locked ?: return
        val secret = _state.value.unlock?.secret?.takeIf { it.isNotBlank() } ?: return
        importFrom(read, secret)
    }

    /** Leaves the password page, stopping a try under way. */
    fun cancelUnlock() {
        reading?.cancel()
        reading = null
        locked = null
        _state.update { it.copy(unlock = null, working = null) }
        cancelImport()
    }

    /** A refusal shows where the owner is: on the password page once there is one, else on the card. */
    private fun refused(text: UiText) = _state.update {
        if (it.unlock != null) {
            it.copy(working = null, unlock = it.unlock.copy(problem = text))
        } else {
            it.copy(working = null, pendingImport = null, message = importProblem(text))
        }
    }

    private fun importFrom(read: ReadFile, secret: String?) {
        if (_state.value.busy) return
        _state.update { it.copy(working = DataCard.Import, message = null, unlock = it.unlock?.copy(problem = null)) }
        reading = viewModelScope.launch {
            if (secret != null) photos.free()
            val previous = pending
            pending = null
            if (previous != null) discardQuietly(previous)
            var result: DataResult<PreparedImport>? = null
            try {
                read { source -> result = transfer.prepareImport(source, secret) }
            } catch (e: CancellationException) {
                discardStaged(result)
                throw e
            } catch (e: Exception) {
                // The file was staged but closing or reading it failed afterwards: nothing may keep it.
                discardStaged(result)
                refused(uiText(Res.string.data_read_failed_reason, e.message?.let(UiText::Raw) ?: uiText(Res.string.data_unknown_error)))
                return@launch
            }
            when (val r = result) {
                is DataResult.Success -> {
                    val prepared = r.data
                    pending = prepared
                    locked = null
                    val doc = prepared.document
                    // Any kind of photo the file lacks is one the import removes: never unsaid.
                    val loss = when {
                        prepared.photoCount == 0 -> PhotoLoss.ALL
                        doc.personPhotos.isEmpty() -> PhotoLoss.PEOPLE
                        doc.photos.isEmpty() -> PhotoLoss.ENTRIES
                        else -> null
                    }
                    val count = try {
                        when (loss) {
                            PhotoLoss.ALL -> journal.photoCount()
                            PhotoLoss.PEOPLE -> personPhotos.count()
                            PhotoLoss.ENTRIES -> journal.entryPhotoCount()
                            null -> DataResult.Success(0)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        DataResult.Error(e)
                    }
                    val lost = (count as? DataResult.Success)?.data
                    _state.update {
                        it.copy(
                            working = null,
                            unlock = null,
                            pendingImport = ImportPreview(doc.entries.size, doc.people.size, doc.trackers.size, loss.takeIf { lost != 0 }, lost),
                        )
                    }
                }

                is DataResult.Error -> {
                    val e = r.throwable
                    // Found wrapped too (#116): data_refused adds its own sentence, so it never ends "..".
                    val refusal = e.findCause<BackupFormatException>()
                    when (refusal?.problem) {
                        BackupProblem.LOCKED -> {
                            locked = read
                            _state.update { it.copy(working = null, pendingImport = null, unlock = UnlockUiState()) }
                        }

                        // Said to someone who is about to try again: that nothing changed goes without saying.
                        BackupProblem.WRONG_SECRET, BackupProblem.NOT_ENOUGH_MEMORY -> refused(refusal.text())

                        null -> refused(uiText(Res.string.data_read_failed_reason, e.reasonText(uiText(Res.string.data_database_error))))

                        else -> refused(uiText(Res.string.data_refused, refusal.text()))
                    }
                }

                else -> refused(uiText(Res.string.data_read_failed))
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
            val before = _state.value.encryption
            // From here the transfer owns the staging: a failed commit cleans up after itself.
            when (val result = transfer.commitImport(prepared)) {
                is DataResult.Success -> {
                    // Another file was restored instead: what arrived is no longer worth asking about at each start.
                    quietly { if (restoresArrived) phoneBackup?.restored() else phoneBackup?.decline() }
                    // The rows are replaced; the photos may still wait for start-up recovery.
                    val photosPending = try {
                        photoRecovery.pending()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        false
                    }
                    val turnedOn = prepared.locks != null && before !is EncryptionCard.On && encryption.state.first() is EncryptionState.On
                    _state.update {
                        it.copy(
                            working = null,
                            committing = false,
                            imported = true,
                            importPhotosPending = photosPending,
                            importTurnedEncryptionOn = turnedOn,
                        )
                    }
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

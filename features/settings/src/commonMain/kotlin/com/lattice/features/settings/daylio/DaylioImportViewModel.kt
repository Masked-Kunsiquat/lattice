package com.lattice.features.settings.daylio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.daylio.ActivityChoice
import com.lattice.core.data.daylio.ActivityRow
import com.lattice.core.data.daylio.CreateFile
import com.lattice.core.data.daylio.DAYLIO_ALREADY_IMPORTED
import com.lattice.core.data.daylio.DAYLIO_DAMAGED
import com.lattice.core.data.daylio.DAYLIO_NOT_A_BACKUP
import com.lattice.core.data.daylio.DAYLIO_TOO_MUCH_PHOTO_DATA
import com.lattice.core.data.daylio.DaylioBackup
import com.lattice.core.data.daylio.DaylioFormatException
import com.lattice.core.data.daylio.DaylioImportReport
import com.lattice.core.data.daylio.DaylioImporter
import com.lattice.core.data.daylio.DaylioSummary
import com.lattice.core.data.daylio.DaylioTagGroup
import com.lattice.core.data.daylio.OpenFile
import com.lattice.core.data.daylio.ZipWalker
import com.lattice.core.data.daylio.defaultRows
import com.lattice.core.data.daylio.readDaylio
import com.lattice.core.data.daylio.saveOtherAttachments
import com.lattice.core.data.daylio.sleepHours
import com.lattice.core.data.daylio.sleepTracker
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The Daylio import screen's steps. */
sealed interface DaylioImportState {
    data object Idle : DaylioImportState
    data object Reading : DaylioImportState

    data class Mapping(
        val summary: DaylioSummary,
        val rows: List<ActivityRow>,
        val groups: List<DaylioTagGroup>,
        val sleepAvailable: Boolean,
        val existingTrackers: List<TrackerEntity>,
        /** Why the last import attempt stopped; the rows are kept so it can be tried again. */
        val error: String? = null,
    ) : DaylioImportState

    data class Importing(val done: Int, val total: Int) : DaylioImportState {
        /** Every photo is stored (or there are none): the entries are being written. */
        val addingEntries: Boolean get() = done >= total
    }

    /** The other attachments are being copied into the folder the owner picked. */
    data object SavingAttachments : DaylioImportState

    /** The import is written; [count] other attachments can be saved to a folder. */
    data class Attachments(val report: DaylioImportReport, val count: Int) : DaylioImportState

    /** The import is written; the app restarts from here. */
    data class Done(val report: DaylioImportReport, val attachmentsMessage: String? = null) : DaylioImportState {
        val message: String get() = doneMessage(report)
    }

    data class Failed(val message: String) : DaylioImportState
}

private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

/** The confirm dialog's question. */
fun confirmQuestion(s: DaylioSummary): String {
    val base = "Add ${plural(s.entries, "entry", "entries")} and ${plural(s.photos, "photo", "photos")} from Daylio?"
    return if (s.others > 0) {
        "$base ${plural(s.others, "other attachment", "other attachments")} can be saved to a folder afterwards."
    } else {
        base
    }
}

/** "Imported N entries." plus " M photos couldn't be included." when M > 0. */
fun doneMessage(r: DaylioImportReport): String {
    val base = "Imported ${plural(r.entries, "entry", "entries")}."
    return if (r.photosLeftOut > 0) "$base ${plural(r.photosLeftOut, "photo", "photos")} couldn't be included." else base
}

/**
 * Drives the Daylio import: read and check the picked file, show the mapping, import, offer to
 * save other attachments. [zip] is null where no zip reader exists (the screen's entry is hidden).
 * Logs nothing.
 */
class DaylioImportViewModel(
    private val importer: DaylioImporter,
    private val trackers: TrackerRepository,
    private val zip: ZipWalker?,
) : ViewModel() {
    val available: Boolean = zip != null

    private val _state = MutableStateFlow<DaylioImportState>(DaylioImportState.Idle)
    val state: StateFlow<DaylioImportState> = _state.asStateFlow()

    private var backup: DaylioBackup? = null
    private var open: OpenFile? = null

    fun onFilePicked(open: OpenFile) {
        val zip = zip ?: return
        if (_state.value is DaylioImportState.Importing) return
        _state.value = DaylioImportState.Reading
        viewModelScope.launch {
            _state.value = try {
                // Decoding a large backup's JSON must not hold the main thread.
                val read = withContext(Dispatchers.Default) { readDaylio(open, zip) }
                when (val summary = importer.summarize(read)) {
                    is DataResult.Success -> {
                        backup = read
                        this@DaylioImportViewModel.open = open
                        val all = trackers.all().first()
                        DaylioImportState.Mapping(
                            summary = summary.data,
                            rows = defaultRows(read.document, all),
                            groups = read.document.tagGroups.sortedBy { it.order },
                            sleepAvailable = sleepTracker(all) != null,
                            // Taps fit toggle and count trackers; unarchived ones first.
                            existingTrackers = all.filter { it.kind == TrackerKind.TOGGLE || it.kind == TrackerKind.COUNT }
                                .sortedBy { it.archived },
                        )
                    }
                    is DataResult.Error -> DaylioImportState.Failed(summary.throwable.userMessage(READ_FAILED))
                    DataResult.Loading -> error("summarize returned Loading")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DaylioFormatException) {
                DaylioImportState.Failed(e.message ?: DAYLIO_DAMAGED)
            } catch (e: Exception) {
                DaylioImportState.Failed(e.userMessage(READ_FAILED))
            }
        }
    }

    /** Sets one activity's choice. Sleep hours apply only to an hour-range name, and only when the Sleep tracker exists. */
    fun setChoice(tagId: Long, choice: ActivityChoice) = updateRows { row ->
        if (row.tagId == tagId) row.withChoice(choice) else row
    }

    /** Sets every activity in a group; sleep hours apply only to the group's hour-range rows, each with its own hours. */
    fun setGroup(groupId: Long, choice: ActivityChoice) = updateRows { row ->
        if (row.groupId == groupId) row.withChoice(choice) else row
    }

    private fun ActivityRow.withChoice(choice: ActivityChoice): ActivityRow {
        val mapping = _state.value as? DaylioImportState.Mapping ?: return this
        if (choice !is ActivityChoice.SleepHours) return copy(choice = choice)
        val hours = sleepHours(name)
        if (!mapping.sleepAvailable || hours == null) return this
        return copy(choice = ActivityChoice.SleepHours(hours))
    }

    /** Any change to the choices clears the last attempt's error. */
    private fun updateRows(change: (ActivityRow) -> ActivityRow) {
        val mapping = _state.value as? DaylioImportState.Mapping ?: return
        _state.value = mapping.copy(rows = mapping.rows.map(change), error = null)
    }

    /**
     * Imports with the current choices. The importer's transaction runs to the end even if this
     * screen goes away meanwhile; a second attempt with the same file is then refused as a duplicate.
     */
    fun startImport() {
        val mapping = _state.value as? DaylioImportState.Mapping ?: return
        val backup = backup ?: return
        val open = open ?: return
        val zip = zip ?: return
        _state.value = DaylioImportState.Importing(0, mapping.summary.photos)
        viewModelScope.launch {
            val result = importer.import(backup, mapping.rows, open, zip) { done, total ->
                _state.value = DaylioImportState.Importing(done, total)
            }
            _state.value = when (result) {
                is DataResult.Success ->
                    if (mapping.summary.others > 0) {
                        DaylioImportState.Attachments(result.data, mapping.summary.others)
                    } else {
                        DaylioImportState.Done(result.data)
                    }
                is DataResult.Error -> {
                    // Nothing was written. A problem with the file itself means choosing another
                    // one; anything else keeps the mapping, so a retry doesn't mean redoing every row.
                    val message = result.throwable.userMessage(IMPORT_FAILED)
                    if (message in FILE_ERRORS) DaylioImportState.Failed(message) else mapping.copy(error = message)
                }
                DataResult.Loading -> error("import returned Loading")
            }
        }
    }

    /** Saves the other attachments through [create] (a folder the owner picked), then finishes. */
    fun saveAttachments(create: CreateFile) {
        val current = _state.value as? DaylioImportState.Attachments ?: return
        val backup = backup ?: return
        val open = open ?: return
        val zip = zip ?: return
        _state.value = DaylioImportState.SavingAttachments
        viewModelScope.launch {
            val message = when (val saved = saveOtherAttachments(backup, open, zip, create)) {
                is DataResult.Success -> "${plural(saved.data, "other attachment", "other attachments")} saved."
                // The import is already written: never reuse the import's "nothing was added" text here.
                is DataResult.Error -> (saved.throwable as? AppError.ValidationError)?.message
                    ?.let { "The other attachments couldn't be saved: $it" }
                    ?: "The other attachments couldn't be saved."
                DataResult.Loading -> null
            }
            _state.value = DaylioImportState.Done(current.report, message)
        }
    }

    fun skipAttachments() {
        val current = _state.value as? DaylioImportState.Attachments ?: return
        _state.value = DaylioImportState.Done(current.report)
    }

    /** Back to the start after a failure. */
    fun reset() {
        if (_state.value is DaylioImportState.Failed) _state.value = DaylioImportState.Idle
    }
}

private const val READ_FAILED = "Couldn't read this file. Try again."
private const val IMPORT_FAILED = "The import didn't finish. Try again." // the mapping banner adds that nothing was added

/** Problems with the file itself: the screen goes back to choosing a file. */
private val FILE_ERRORS = setOf(DAYLIO_ALREADY_IMPORTED, DAYLIO_TOO_MUCH_PHOTO_DATA, DAYLIO_DAMAGED, DAYLIO_NOT_A_BACKUP)

/** A user-facing message: an [AppError]'s own (validation copy), or [fallback]. */
private fun Throwable.userMessage(fallback: String): String = when (this) {
    is AppError.ValidationError -> message ?: DAYLIO_DAMAGED
    is DaylioFormatException -> message ?: DAYLIO_DAMAGED
    else -> fallback
}

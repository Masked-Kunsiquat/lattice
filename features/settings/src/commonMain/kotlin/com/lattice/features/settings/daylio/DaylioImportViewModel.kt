package com.lattice.features.settings.daylio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.daylio.ActivityChoice
import com.lattice.core.data.daylio.ActivityRow
import com.lattice.core.data.daylio.CreateFile
import com.lattice.core.data.daylio.DaylioBackup
import com.lattice.core.data.daylio.DaylioFormatException
import com.lattice.core.data.daylio.DaylioImportReport
import com.lattice.core.data.daylio.DaylioImporter
import com.lattice.core.data.daylio.DaylioProblem
import com.lattice.core.data.daylio.DaylioSummary
import com.lattice.core.data.daylio.DaylioTagGroup
import com.lattice.core.data.daylio.OpenFile
import com.lattice.core.data.daylio.ZipWalker
import com.lattice.core.data.daylio.defaultRows
import com.lattice.core.data.daylio.otherAttachmentCount
import com.lattice.core.data.daylio.readDaylio
import com.lattice.core.data.daylio.saveOtherAttachments
import com.lattice.core.data.daylio.sleepHours
import com.lattice.core.data.daylio.sleepTracker
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.findCause
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.text.uiPlural
import com.lattice.core.ui.text.uiText
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.daylio_attachments_failed
import com.lattice.features.settings.resources.daylio_attachments_failed_reason
import com.lattice.features.settings.resources.daylio_attachments_saved
import com.lattice.features.settings.resources.daylio_confirm_question
import com.lattice.features.settings.resources.daylio_confirm_question_others
import com.lattice.features.settings.resources.daylio_done
import com.lattice.features.settings.resources.daylio_done_left_out
import com.lattice.features.settings.resources.daylio_entries
import com.lattice.features.settings.resources.daylio_import_failed
import com.lattice.features.settings.resources.daylio_other_attachments
import com.lattice.features.settings.resources.daylio_photos
import com.lattice.features.settings.resources.daylio_read_failed
import com.lattice.features.settings.text.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        val error: UiText? = null,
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
    data class Done(val report: DaylioImportReport, val attachmentsMessage: UiText? = null) : DaylioImportState {
        val message: UiText get() = doneMessage(report)
    }

    /**
     * The file was refused. [others] is set only when it was refused as already imported and still
     * holds other attachments, which can be saved from it alone (#102); [savingOthers] while they
     * are copied, then [othersResult].
     */
    data class Failed(
        val message: UiText,
        val others: Int = 0,
        val savingOthers: Boolean = false,
        val othersResult: OthersResult? = null,
    ) : DaylioImportState
}

/** What saving a refused backup's other attachments came to: [saved] false is a failure. */
data class OthersResult(val text: UiText, val saved: Boolean)

/**
 * Back stays on the screen while an import runs and once it is written (the app must restart), and
 * while a refused backup's other attachments are copied (leaving would stop the copy half done).
 */
val DaylioImportState.holdsBack: Boolean
    get() = this is DaylioImportState.Importing || this is DaylioImportState.SavingAttachments ||
        this is DaylioImportState.Attachments || this is DaylioImportState.Done ||
        (this is DaylioImportState.Failed && savingOthers)

/** The confirm dialog's question. */
fun confirmQuestion(s: DaylioSummary): UiText {
    val entries = uiPlural(Res.plurals.daylio_entries, s.entries, s.entries)
    val photos = uiPlural(Res.plurals.daylio_photos, s.photos, s.photos)
    return if (s.others > 0) {
        uiText(Res.string.daylio_confirm_question_others, entries, photos, uiPlural(Res.plurals.daylio_other_attachments, s.others, s.others))
    } else {
        uiText(Res.string.daylio_confirm_question, entries, photos)
    }
}

/** "Imported N entries." plus " M photos couldn't be included." when M > 0. */
fun doneMessage(r: DaylioImportReport): UiText {
    val entries = uiPlural(Res.plurals.daylio_entries, r.entries, r.entries)
    return if (r.photosLeftOut > 0) {
        uiText(Res.string.daylio_done_left_out, entries, uiPlural(Res.plurals.daylio_photos, r.photosLeftOut, r.photosLeftOut))
    } else {
        uiText(Res.string.daylio_done, entries)
    }
}

/**
 * Where a failed import leaves the screen: a problem with the file itself goes back to choosing a
 * file; anything else keeps [mapping] with a banner, so a retry doesn't mean redoing every row.
 * Nothing was written either way.
 */
internal fun importFailed(mapping: DaylioImportState.Mapping, error: Throwable): DaylioImportState {
    val problem = error.daylioProblem()
    val message = error.userMessage(uiText(Res.string.daylio_import_failed))
    // A duplicate the importer only caught now (the journal changed since the check) still offers
    // the backup's other attachments, as one refused at pick time does (feature review on #184).
    val others = if (problem == DaylioProblem.ALREADY_IMPORTED) mapping.summary.others else 0
    return if (problem?.aboutTheFile == true) DaylioImportState.Failed(message, others) else mapping.copy(error = message)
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

    /** What each picked folder already holds of this backup's other attachments: a retry skips them (#186). */
    private val savedIn = HashMap<String, MutableSet<String>>()

    fun onFilePicked(open: OpenFile) {
        val zip = zip ?: return
        if (_state.value is DaylioImportState.Importing) return
        if ((_state.value as? DaylioImportState.Failed)?.savingOthers == true) return
        backup = null
        this.open = null
        savedIn.clear()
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

                    is DataResult.Error -> refused(read, open, summary.throwable)

                    DataResult.Loading -> error("summarize returned Loading")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: DaylioFormatException) {
                DaylioImportState.Failed(e.problem.text())
            } catch (e: Exception) {
                DaylioImportState.Failed(e.userMessage(uiText(Res.string.daylio_read_failed)))
            }
        }
    }

    /**
     * The file was refused at the summary. One already in the journal still offers its other
     * attachments (#102): the backup and its opener are kept for [saveRefusedAttachments].
     */
    private fun refused(read: DaylioBackup, open: OpenFile, error: Throwable): DaylioImportState.Failed {
        val message = error.userMessage(uiText(Res.string.daylio_read_failed))
        val others = if (error.daylioProblem() == DaylioProblem.ALREADY_IMPORTED) otherAttachmentCount(read) else 0
        if (others > 0) {
            backup = read
            this.open = open
        }
        return DaylioImportState.Failed(message, others = others)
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

                is DataResult.Error -> importFailed(mapping, result.throwable)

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
                is DataResult.Success -> uiText(Res.string.daylio_attachments_saved, uiPlural(Res.plurals.daylio_other_attachments, saved.data, saved.data))

                // The import is already written: never reuse the import's "nothing was added" text here.
                is DataResult.Error -> saved.throwable.attachmentsFailed()

                DataResult.Loading -> null
            }
            _state.value = DaylioImportState.Done(current.report, message)
        }
    }

    /**
     * Saves the other attachments of a backup refused as already imported, through [create] (a
     * folder the owner picked, [folder] its id). Writes nothing to the journal; the screen stays on
     * the refusal, and a retry into the same folder saves only what is missing.
     */
    fun saveRefusedAttachments(folder: String, create: CreateFile) {
        val current = _state.value as? DaylioImportState.Failed ?: return
        if (current.others == 0 || current.savingOthers) return
        val backup = backup ?: return
        val open = open ?: return
        val zip = zip ?: return
        _state.value = current.copy(savingOthers = true, othersResult = null)
        viewModelScope.launch {
            val result = when (val saved = saveOtherAttachments(backup, open, zip, create, savedIn.getOrPut(folder) { mutableSetOf() })) {
                is DataResult.Success -> OthersResult(
                    uiText(Res.string.daylio_attachments_saved, uiPlural(Res.plurals.daylio_other_attachments, saved.data, saved.data)),
                    saved = true,
                )

                is DataResult.Error -> OthersResult(saved.throwable.attachmentsFailed(), saved = false)

                DataResult.Loading -> null
            }
            _state.value = current.copy(savingOthers = false, othersResult = result)
        }
    }

    fun skipAttachments() {
        val current = _state.value as? DaylioImportState.Attachments ?: return
        _state.value = DaylioImportState.Done(current.report)
    }

    /** Back to the start after a failure (not while a refused backup's attachments are being saved). */
    fun reset() {
        val failed = _state.value as? DaylioImportState.Failed ?: return
        if (failed.savingOthers) return
        backup = null
        open = null
        _state.value = DaylioImportState.Idle
    }
}

/** Why the other attachments couldn't be saved; never the import's "nothing was added" text. */
private fun Throwable.attachmentsFailed(): UiText =
    (this as? AppError.ValidationError)
        ?.let { uiText(Res.string.daylio_attachments_failed_reason, it.userMessage(uiText(Res.string.daylio_attachments_failed))) }
        ?: uiText(Res.string.daylio_attachments_failed)

/** The Daylio refusal anywhere in this error's cause chain (#118), or null. */
private fun Throwable.daylioProblem(): DaylioProblem? =
    findCause<AppError.ValidationError.DaylioRefused>()?.problem ?: findCause<DaylioFormatException>()?.problem

/**
 * What to show for [this]: a Daylio refusal or an input refusal anywhere in its cause chain, worded;
 * another validation error as a damaged file; otherwise [fallback].
 */
private fun Throwable.userMessage(fallback: UiText): UiText {
    daylioProblem()?.let { return it.text() }
    findCause<AppError.ValidationError.Refused>()?.let { return it.problem.text() }
    return if (this is AppError.ValidationError) DaylioProblem.DAMAGED.text() else fallback
}

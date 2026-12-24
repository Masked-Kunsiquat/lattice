package com.lattice.features.settings.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.repository.TrackerRepository
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import com.lattice.core.data.time.AppClock
import com.lattice.features.settings.AppInfo
import com.lattice.features.settings.AutoBackupSettings
import com.lattice.features.settings.BackupSummary
import com.lattice.features.settings.backupSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.datetime.LocalDate

/** The labels row: the first three names as stored, and whether there are more. */
data class LabelsSummary(val firstNames: List<String>, val more: Boolean)

/** A null minute is a reminder that's off; [pausedUntil] only while it's still in the future. */
data class RemindersSummary(val digestMinute: Int?, val pausedUntil: LocalDate?, val checkInMinute: Int?)

/** What the Settings home's rows say (#168). Each null part is not read yet or unreadable: its row shows its static subtitle. */
data class SettingsHomeUiState(
    val today: LocalDate,
    val boardCount: Int? = null,
    val labels: LabelsSummary? = null,
    val categoryCount: Int? = null,
    val reminders: RemindersSummary? = null,
    val suggestionsOn: Boolean? = null,
    /** Null where AutoBackupSettings isn't bound, or until it's read. */
    val backup: BackupSummary? = null,
    /** The chosen mood face style; null where AppearanceSettings isn't bound, or until it's read. */
    val moodFaces: MoodFaceStyle? = null,
    val version: String? = null,
)

/**
 * Reads the Settings home's subtitles. Each part is its own flow that becomes null when it can't
 * be read, so one unreadable setting leaves the others live. It never asks Nano for its status
 * (that can start a model download): suggestions are only on or off.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsHomeViewModel(
    trackers: TrackerRepository,
    relationships: RelationshipRepository,
    memory: PersonMemoryRepository,
    reminders: ReminderSettings,
    suggestions: SuggestionSettings,
    backups: AutoBackupSettings?,
    appInfo: AppInfo?,
    appearance: AppearanceSettings?,
    private val clock: AppClock,
) : ViewModel() {
    private val today = MutableStateFlow(clock.today())

    // Each refresh re-reads every part: a read that failed is tried again, and the backup's
    // staleness is judged against the clock afresh. Each part starts as null (outside the refresh,
    // so a resume never resets a live row), so no row waits for another part's first read.
    private val refreshes = MutableStateFlow(0)

    private val boardCount: Flow<Int?> = refreshes.flatMapLatest {
        trackers.board().map<_, Int?> { it.size }.orNull()
    }.seeded()

    private val labels: Flow<LabelsSummary?> = refreshes.flatMapLatest {
        relationships.labels().map { all ->
            val names = all.map { it.name }
            if (names.isEmpty()) null else LabelsSummary(names.take(LABELS_SHOWN), more = names.size > LABELS_SHOWN)
        }.orNull()
    }.seeded()

    private val categoryCount: Flow<Int?> = refreshes.flatMapLatest {
        memory.categories().map<_, Int?> { all -> all.count { !it.hidden } }.orNull()
    }.seeded()

    private val storedReminders: Flow<StoredReminders?> = refreshes.flatMapLatest {
        combine(
            reminders.digestEnabled,
            reminders.digestMinute,
            reminders.pausedUntil,
            reminders.checkInEnabled,
            reminders.checkInMinute,
        ) { digest, digestAt, paused, checkIn, checkInAt ->
            StoredReminders(digest, digestAt, paused, checkIn, checkInAt) as StoredReminders?
        }.orNull()
    }.seeded()

    // A pause that has ended (today >= its day) is not shown, as on the Reminders page.
    private val remindersSummary: Flow<RemindersSummary?> = combine(storedReminders, today) { r, day ->
        r?.let {
            RemindersSummary(
                digestMinute = if (it.digest) it.digestAt else null,
                pausedUntil = it.paused?.takeIf { until -> it.digest && day < until },
                checkInMinute = if (it.checkIn) it.checkInAt else null,
            )
        }
    }

    private val suggestionsOn: Flow<Boolean?> = refreshes.flatMapLatest {
        suggestions.enabled.map<_, Boolean?> { it }.orNull()
    }.seeded()

    private val backup: Flow<BackupSummary?> = if (backups == null) {
        flowOf(null)
    } else {
        refreshes.flatMapLatest {
            combine(
                combine(backups.folderUri, backups.folderLost, backups.lastBackup) { folder, lost, last -> Triple(folder, lost, last) },
                combine(backups.folderSetAt, backups.lastFailure, backups.lastPhotosLeftOut) { setAt, failure, leftOut -> Triple(setAt, failure, leftOut) },
            ) { (folder, lost, last), (setAt, failure, leftOut) ->
                backupSummary(folder, lost, last, setAt, failure, leftOut, clock.now(), clock.timeZone()) as BackupSummary?
            }.orNull()
        }.seeded()
    }

    private val moodFaces: Flow<MoodFaceStyle?> = if (appearance == null) {
        flowOf(null)
    } else {
        refreshes.flatMapLatest { appearance.moodFaces.map<_, MoodFaceStyle?> { it }.orNull() }.seeded()
    }

    private val version = appInfo?.versionName

    val state: StateFlow<SettingsHomeUiState> = combine(
        combine(today, boardCount, labels, categoryCount, remindersSummary) { day, board, names, categories, reminder ->
            SettingsHomeUiState(day, board, names, categories, reminder, version = version)
        },
        suggestionsOn,
        backup,
        moodFaces,
    ) { partial, on, backed, faces -> partial.copy(suggestionsOn = on, backup = backed, moodFaces = faces) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsHomeUiState(clock.today(), version = version))

    /** Reads the clock again (the screen calls it on resume): a backup can go stale and a pause end with no settings change. */
    fun refresh() {
        today.value = clock.today()
        refreshes.update { it + 1 }
    }

    private data class StoredReminders(val digest: Boolean, val digestAt: Int, val paused: LocalDate?, val checkIn: Boolean, val checkInAt: Int)

    private companion object {
        const val LABELS_SHOWN = 3
    }
}

/** Starts a part as null (its row's static subtitle) until its first read: `combine` waits for every part, so one slow read would hold back every row. */
private fun <T> Flow<T?>.seeded(): Flow<T?> = onStart { emit(null) }

/** A part that can't be read becomes null (its row's static subtitle), never a crash of the whole screen. */
private fun <T> Flow<T?>.orNull(): Flow<T?> = catch { e ->
    if (e is CancellationException) throw e
    emit(null)
}

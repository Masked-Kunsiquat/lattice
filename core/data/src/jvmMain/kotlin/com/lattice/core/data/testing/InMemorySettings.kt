package com.lattice.core.data.testing

import com.lattice.core.data.model.PeopleSort
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.core.data.settings.ReminderSettings
import com.lattice.core.data.settings.SuggestionSettings
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.datetime.LocalDate

/** Defaults: digest off at 19:00, check-in reminder off at 21:00, no pause. */
class InMemoryReminderSettings : ReminderSettings {
    private val digest = MutableStateFlow(false)
    private val digestAt = MutableStateFlow(1140)
    private val paused = MutableStateFlow<LocalDate?>(null)
    private val checkIn = MutableStateFlow(false)
    private val checkInAt = MutableStateFlow(1260)
    private val offered = MutableStateFlow(false)

    override val digestEnabled: Flow<Boolean> = digest
    override val digestMinute: Flow<Int> = digestAt
    override val pausedUntil: Flow<LocalDate?> = paused
    override val checkInEnabled: Flow<Boolean> = checkIn
    override val checkInMinute: Flow<Int> = checkInAt
    override val checkInOffered: Flow<Boolean> = offered

    override suspend fun setDigestEnabled(enabled: Boolean) {
        digest.value = enabled
    }
    override suspend fun setDigestMinute(minute: Int) {
        digestAt.value = minute
    }
    override suspend fun pauseDigest(until: LocalDate?) {
        paused.value = until
    }
    override suspend fun setCheckInEnabled(enabled: Boolean) {
        checkIn.value = enabled
    }
    override suspend fun setCheckInMinute(minute: Int) {
        checkInAt.value = minute
    }
    override suspend fun markCheckInOffered() {
        offered.value = true
    }
}

/** Default: suggestions off. */
class InMemorySuggestionSettings : SuggestionSettings {
    private val state = MutableStateFlow(false)
    override val enabled: Flow<Boolean> = state
    override suspend fun setEnabled(enabled: Boolean) {
        state.value = enabled
    }
}

/** Default: [MoodFaceStyle.DEFAULT]. [failSaves] makes every save throw, as an unwritable settings file would. */
class InMemoryAppearanceSettings : AppearanceSettings {
    private val state = MutableStateFlow(MoodFaceStyle.DEFAULT)
    var failSaves = false
    override val moodFaces: Flow<MoodFaceStyle> = state
    override suspend fun setMoodFaces(style: MoodFaceStyle) {
        if (failSaves) throw IOException("unwritable")
        state.value = style
    }

    private val sort = MutableStateFlow(PeopleSort.DEFAULT)
    override val peopleSort: Flow<PeopleSort> = sort
    override suspend fun setPeopleSort(sort: PeopleSort) {
        if (failSaves) throw IOException("unwritable")
        this.sort.value = sort
    }
}

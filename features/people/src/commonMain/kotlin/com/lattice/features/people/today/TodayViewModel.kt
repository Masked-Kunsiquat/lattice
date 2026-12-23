package com.lattice.features.people.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.reminders.TodayPlan
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.people_could_not_snooze
import com.lattice.features.people.resources.people_could_not_unsnooze
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** A Today plan and the day it was made for (from the same clock read, so they never disagree). */
data class TodayView(val plan: TodayPlan, val today: LocalDate)

/** What the Today screen can do. [TodayViewModel] implements it; tests pass a fake. */
interface TodayActions {
    fun snooze(key: String, days: Int)
    fun unsnooze(key: String)
}

class TodayViewModel(
    private val reminders: ReminderRepository,
    private val clock: AppClock,
) : ViewModel(), TodayActions {
    // The plan is for this day in this zone (a stay-in-touch start date depends on the zone);
    // a new value, only when either has changed, re-plans.
    private val day = MutableStateFlow(clock.today() to clock.timeZone())

    /** Null until the first plan arrives. Each plan carries the day it was made for, which its dates are shown against. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<TodayView?> = day
        .flatMapLatest { reminders.datedToday() }
        .map { TodayView(it.plan, it.day) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    fun clearMessage() {
        _message.value = null
    }

    /**
     * The repository flow doesn't tick at midnight, so the screen calls this on resume. It re-plans
     * only if the date or the time zone has changed since (the same day is not collected again).
     */
    fun refreshDay() {
        day.value = clock.today() to clock.timeZone()
    }

    override fun snooze(key: String, days: Int) {
        viewModelScope.launch {
            if (reminders.snooze(key, days) is DataResult.Error) _message.value = uiText(Res.string.people_could_not_snooze)
        }
    }

    override fun unsnooze(key: String) {
        viewModelScope.launch {
            if (reminders.unsnooze(key) is DataResult.Error) _message.value = uiText(Res.string.people_could_not_unsnooze)
        }
    }
}

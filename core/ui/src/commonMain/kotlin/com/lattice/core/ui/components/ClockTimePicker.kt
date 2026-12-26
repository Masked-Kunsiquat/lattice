package com.lattice.core.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import com.lattice.core.ui.text.LocalUses24HourClock

/**
 * A time picker's state on the phone's 12 or 24-hour clock. One already open follows a change of
 * that setting too, and keeps the time picked so far.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberClockTimePickerState(hour: Int, minute: Int): TimePickerState {
    val uses24Hour = LocalUses24HourClock.current
    val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = uses24Hour)
    SideEffect { state.is24hour = uses24Hour }
    return state
}

package com.lattice.core.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TimePickerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.lattice.core.ui.text.LocalUses24HourClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class ClockTimePickerTest {
    @Test fun anOpenPickerFollowsTheClockSettingAndKeepsTheTime() = runComposeUiTest {
        var uses24Hour by mutableStateOf(false)
        lateinit var picker: TimePickerState
        setContent {
            CompositionLocalProvider(LocalUses24HourClock provides uses24Hour) { picker = rememberClockTimePickerState(hour = 9, minute = 30) }
        }
        runOnIdle {
            assertFalse(picker.is24hour)
            picker.hour = 21
            uses24Hour = true
        }
        runOnIdle {
            assertTrue(picker.is24hour)
            assertEquals(21 to 30, picker.hour to picker.minute)
        }
    }
}

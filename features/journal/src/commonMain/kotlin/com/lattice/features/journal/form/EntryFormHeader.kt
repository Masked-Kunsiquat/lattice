package com.lattice.features.journal.form

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.lattice.core.ui.components.FormHeader
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.LocalUses24HourClock
import com.lattice.core.ui.text.formatWeekdayDate
import com.lattice.core.ui.text.timeText
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.cancel
import com.lattice.features.journal.resources.delete
import com.lattice.features.journal.resources.form_close
import com.lattice.features.journal.resources.more_options
import com.lattice.features.journal.resources.ok
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

/**
 * The form's header (#162): Close, the date and time chips (`entry-date`,
 * `entry-time`, each opening its picker, which hands the new time to [onOccurredAt] in [zone]), and,
 * when [onDelete] is given, a ⋮ menu whose Delete calls it (the caller confirms). [local] is the time
 * shown, [today] the day the date is named against. While [timeEnabled] is false (a save runs, or is
 * done) the chips wait and an open picker closes, so a picked time is never dropped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryFormHeader(
    onClose: () -> Unit,
    local: LocalDateTime,
    zone: TimeZone,
    today: LocalDate,
    timeEnabled: Boolean,
    onOccurredAt: (Instant) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(timeEnabled) {
        if (!timeEnabled) {
            pickingDate = false
            pickingTime = false
        }
    }
    FormHeader(
        closeText = stringResource(Res.string.form_close),
        onClose = onClose,
        closeModifier = Modifier.testTag("form-close"),
    ) {
        // With large text the chips scroll rather than squeeze out ⋮, the only way to Delete.
        Row(
            modifier = Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Spacing.item),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AssistChip(
                onClick = { pickingDate = true },
                enabled = timeEnabled,
                label = { Text(formatWeekdayDate(local.date, today)) },
                modifier = Modifier.testTag("entry-date"),
            )
            AssistChip(
                onClick = { pickingTime = true },
                enabled = timeEnabled,
                label = { Text(timeText(local.time)) },
                modifier = Modifier.testTag("entry-time"),
            )
        }
        if (onDelete != null) {
            var menuOpen by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("form-more")) {
                    Icon(LatticeIcons.More, contentDescription = stringResource(Res.string.more_options))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.delete)) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                        modifier = Modifier.testTag("form-delete"),
                    )
                }
            }
        }
    }

    if (pickingDate && timeEnabled) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = local.date.atUtcMidnightMillis())
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val date = Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.UTC).date
                        onOccurredAt(LocalDateTime(date, local.time).toInstant(zone))
                    }
                    pickingDate = false
                }) { Text(stringResource(Res.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text(stringResource(Res.string.cancel)) } },
        ) { DatePicker(state = pickerState, modifier = Modifier.testTag("entry-date-picker")) }
    }

    if (pickingTime && timeEnabled) {
        val pickerState = rememberTimePickerState(initialHour = local.time.hour, initialMinute = local.time.minute, is24Hour = LocalUses24HourClock.current)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            confirmButton = {
                TextButton(onClick = {
                    onOccurredAt(LocalDateTime(local.date, LocalTime(pickerState.hour, pickerState.minute)).toInstant(zone))
                    pickingTime = false
                }) { Text(stringResource(Res.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text(stringResource(Res.string.cancel)) } },
            text = { TimePicker(state = pickerState) },
        )
    }
}

private fun LocalDate.atUtcMidnightMillis(): Long =
    LocalDateTime(this, LocalTime(0, 0)).toInstant(TimeZone.UTC).toEpochMilliseconds()

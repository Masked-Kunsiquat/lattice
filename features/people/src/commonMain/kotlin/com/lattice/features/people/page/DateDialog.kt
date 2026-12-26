package com.lattice.features.people.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lattice.core.data.model.PersonDate
import com.lattice.core.data.reminders.DateMath
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.text.shortMonth
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.cancel
import com.lattice.features.people.resources.date_add
import com.lattice.features.people.resources.date_day
import com.lattice.features.people.resources.date_delete_text
import com.lattice.features.people.resources.date_delete_title
import com.lattice.features.people.resources.date_edit
import com.lattice.features.people.resources.date_heads_up
import com.lattice.features.people.resources.date_heads_up_hint
import com.lattice.features.people.resources.date_once
import com.lattice.features.people.resources.date_year
import com.lattice.features.people.resources.date_year_optional
import com.lattice.features.people.resources.date_yearly
import com.lattice.features.people.resources.delete
import com.lattice.features.people.resources.label
import com.lattice.features.people.resources.save
import org.jetbrains.compose.resources.stringResource

private val LABEL_CHIPS = listOf("Birthday", "Anniversary")

/**
 * Adds or edits a date. The heads-up follows [DateMath.defaultHeadsUp] of the label until the
 * owner edits it; an empty heads-up means no reminder. The repository checks the values and its
 * message comes back as [error]; unreadable numbers are passed on as out-of-range ones so that
 * the same rules answer.
 */
@Composable
internal fun DateDialog(
    initial: PersonDate?,
    defaultMonth: Int,
    error: String?,
    onSave: (label: String, month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    saving: Boolean = false,
) {
    var label by rememberSaveable { mutableStateOf(initial?.label.orEmpty()) }
    var month by rememberSaveable { mutableIntStateOf(initial?.month ?: defaultMonth) }
    var day by rememberSaveable { mutableStateOf(initial?.day?.toString().orEmpty()) }
    var year by rememberSaveable { mutableStateOf(initial?.year?.toString().orEmpty()) }
    var yearly by rememberSaveable { mutableStateOf(initial?.repeatsYearly ?: true) }
    var headsUp by rememberSaveable {
        mutableStateOf(if (initial != null) initial.headsUpDays?.toString().orEmpty() else DateMath.defaultHeadsUp("").toString())
    }
    var headsUpEdited by rememberSaveable { mutableStateOf(initial != null) }
    var monthMenu by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable { mutableStateOf(false) }

    fun setLabel(value: String) {
        label = value
        if (!headsUpEdited) headsUp = DateMath.defaultHeadsUp(value).toString()
    }

    if (confirming && onDelete != null) {
        ConfirmDialog(
            title = stringResource(Res.string.date_delete_title),
            text = stringResource(Res.string.date_delete_text, initial?.label.orEmpty()),
            confirmText = stringResource(Res.string.delete),
            onConfirm = {
                confirming = false
                onDelete()
            },
            onDismiss = { confirming = false },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) stringResource(Res.string.date_add) else stringResource(Res.string.date_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    readOnly = saving,
                    value = label,
                    onValueChange = ::setLabel,
                    label = { Text(stringResource(Res.string.label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("date-label"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LABEL_CHIPS.forEach { chip ->
                        FilterChip(
                            enabled = !saving,
                            selected = label.trim().equals(chip, ignoreCase = true),
                            onClick = { setLabel(chip) },
                            label = { Text(chip) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box {
                        OutlinedButton(onClick = { monthMenu = true }, enabled = !saving, modifier = Modifier.testTag("date-month")) {
                            Text(shortMonth(month))
                        }
                        DropdownMenu(expanded = monthMenu, onDismissRequest = { monthMenu = false }) {
                            (1..12).forEach { m ->
                                DropdownMenuItem(text = { Text(shortMonth(m)) }, onClick = {
                                    month = m
                                    monthMenu = false
                                })
                            }
                        }
                    }
                    OutlinedTextField(
                        readOnly = saving,
                        value = day,
                        onValueChange = { day = it.filter(Char::isDigit).take(2) },
                        label = { Text(stringResource(Res.string.date_day)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("date-day"),
                    )
                }
                OutlinedTextField(
                    readOnly = saving,
                    value = year,
                    onValueChange = { year = it.filter(Char::isDigit).take(4) },
                    label = { Text(if (yearly) stringResource(Res.string.date_year_optional) else stringResource(Res.string.date_year)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("date-year"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(enabled = !saving, selected = yearly, onClick = { yearly = true }, label = { Text(stringResource(Res.string.date_yearly)) })
                    FilterChip(enabled = !saving, selected = !yearly, onClick = { yearly = false }, label = { Text(stringResource(Res.string.date_once)) })
                }
                OutlinedTextField(
                    readOnly = saving,
                    value = headsUp,
                    onValueChange = {
                        headsUp = it.filter(Char::isDigit).take(2)
                        headsUpEdited = true
                    },
                    label = { Text(stringResource(Res.string.date_heads_up)) },
                    supportingText = { Text(stringResource(Res.string.date_heads_up_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("date-heads-up"),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                onSave(
                    label,
                    month,
                    day.toIntOrNull() ?: 0,
                    year.takeIf { it.isNotBlank() }?.let { it.toIntOrNull() ?: 0 },
                    yearly,
                    headsUp.takeIf { it.isNotBlank() }?.let { it.toIntOrNull() ?: -1 },
                )
            }) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = {
                        confirming = true
                    }, enabled = !saving, modifier = Modifier.testTag("date-delete")) { Text(stringResource(Res.string.delete)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
            }
        },
    )
}

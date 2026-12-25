package com.lattice.features.people.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lattice.core.data.repository.StayInTouchView
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.cancel
import com.lattice.features.people.resources.save
import com.lattice.features.people.resources.stay_in_touch_every_n
import com.lattice.features.people.resources.stay_in_touch_off_choice
import com.lattice.features.people.resources.stay_in_touch_title
import com.lattice.features.people.resources.stay_in_touch_weeks
import com.lattice.features.people.resources.stay_in_touch_weeks_error
import org.jetbrains.compose.resources.stringResource

/** Used when stay in touch was off and the owner picks "Every N weeks". */
private const val DEFAULT_WEEKS = 4

/**
 * Off, or every N weeks (1–52). Off is the "Stop for Sam" control. A number outside 1–52 shows
 * an error here and saves nothing.
 */
@Composable
internal fun StayInTouchDialog(
    personName: String,
    current: StayInTouchView?,
    error: String?,
    onSave: (Int?) -> Unit,
    onDismiss: () -> Unit,
    saving: Boolean = false,
) {
    var on by rememberSaveable { mutableStateOf(current != null) }
    var weeks by rememberSaveable { mutableStateOf((current?.everyWeeks ?: DEFAULT_WEEKS).toString()) }
    var localError by rememberSaveable { mutableStateOf<String?>(null) }
    val weeksOutOfRange = stringResource(Res.string.stay_in_touch_weeks_error)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.stay_in_touch_title, personName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        enabled = !saving,
                        selected = !on,
                        onClick = {
                            on = false
                            localError = null
                        },
                        label = { Text(stringResource(Res.string.stay_in_touch_off_choice)) },
                        modifier = Modifier.testTag("touch-off"),
                    )
                    FilterChip(
                        enabled = !saving,
                        selected = on,
                        onClick = { on = true },
                        label = { Text(stringResource(Res.string.stay_in_touch_every_n)) },
                        modifier = Modifier.testTag("touch-every"),
                    )
                }
                OutlinedTextField(
                    readOnly = saving,
                    value = weeks,
                    onValueChange = {
                        weeks = it
                        localError = null
                    },
                    enabled = on,
                    label = { Text(stringResource(Res.string.stay_in_touch_weeks)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("touch-weeks"),
                )
                (localError ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    if (!on) {
                        onSave(null)
                    } else {
                        val n = weeks.trim().toIntOrNull()
                        if (n == null || n !in 1..52) localError = weeksOutOfRange else onSave(n)
                    }
                },
                modifier = Modifier.testTag("touch-save"),
            ) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

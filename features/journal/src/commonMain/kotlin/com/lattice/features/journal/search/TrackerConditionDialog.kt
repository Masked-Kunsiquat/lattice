package com.lattice.features.journal.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import com.lattice.core.data.db.TrackerKind
import com.lattice.core.data.db.entities.TrackerEntity
import com.lattice.core.data.search.TrackerCondition
import com.lattice.core.data.search.TrackerTest
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.add
import com.lattice.features.journal.resources.cancel
import com.lattice.features.journal.resources.tracker_amount
import com.lattice.features.journal.resources.tracker_at_least
import com.lattice.features.journal.resources.tracker_condition_change
import com.lattice.features.journal.resources.tracker_condition_title
import com.lattice.features.journal.resources.tracker_did_not_have
import com.lattice.features.journal.resources.tracker_had
import com.lattice.features.journal.resources.tracker_under
import org.jetbrains.compose.resources.stringResource

/** Picks a tracker, then a test that fits its kind: had it or not for a toggle, at least or under a number otherwise. */
@Composable
internal fun TrackerConditionDialog(
    trackers: List<TrackerEntity>,
    onAdd: (TrackerCondition) -> Unit,
    onDismiss: () -> Unit,
) {
    var pickedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var negative by rememberSaveable { mutableStateOf(false) }
    var amount by rememberSaveable { mutableStateOf("") }
    val picked = trackers.firstOrNull { it.id == pickedId }
    val test: TrackerTest? = when {
        picked == null -> null
        picked.kind == TrackerKind.TOGGLE -> if (negative) TrackerTest.DidNotHave else TrackerTest.Had
        else -> parseAmount(amount)?.let { if (negative) TrackerTest.Below(it) else TrackerTest.AtLeast(it) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.tracker_condition_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.item)) {
                if (picked == null) {
                    trackers.forEach { t ->
                        Text(
                            "${t.emoji} ${t.label}",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                pickedId = t.id
                                negative = false
                                amount = ""
                            }.padding(vertical = Spacing.item),
                        )
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                        Text("${picked.emoji} ${picked.label}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { pickedId = null }) { Text(stringResource(Res.string.tracker_condition_change)) }
                    }
                    val (yes, no) = if (picked.kind == TrackerKind.TOGGLE) {
                        stringResource(Res.string.tracker_had) to stringResource(Res.string.tracker_did_not_have)
                    } else {
                        stringResource(Res.string.tracker_at_least) to stringResource(Res.string.tracker_under)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                        FilterChip(selected = !negative, onClick = { negative = false }, label = { Text(yes) })
                        FilterChip(selected = negative, onClick = { negative = true }, label = { Text(no) })
                    }
                    if (picked.kind != TrackerKind.TOGGLE) {
                        OutlinedTextField(
                            value = amount,
                            onValueChange = { amount = it.take(12) },
                            singleLine = true,
                            label = { Text(stringResource(Res.string.tracker_amount)) },
                            suffix = picked.unit?.let { u -> { Text(u) } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth().testTag("tracker-amount"),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (picked != null &&
                    test != null
                ) {
                    onAdd(TrackerCondition(picked.id, test))
                }
            }, enabled = test != null) { Text(stringResource(Res.string.add)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

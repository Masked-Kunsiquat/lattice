package com.lattice.features.people.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.model.Gift
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.features.people.label
import kotlinx.datetime.LocalDate

private val OCCASIONS = listOf("Birthday", "Anniversary", "Christmas", "Just because")

/**
 * Adds a gift idea ([initial] null) or edits one. Adding shows "You've given {name}: …" when
 * [givenBefore] finds earlier gifts. Editing also sets the status and both dates: picking a status
 * fills the dates as the repository would stamp them (from [today]), and an emptied date is
 * "unknown". [onSave] gets the status and dates too; adding ignores them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GiftDialog(
    personName: String,
    initial: Gift?,
    today: LocalDate,
    givenBefore: (suspend () -> List<String>)?,
    error: String?,
    onSave: (text: String, occasion: String?, status: GiftStatus, boughtOn: LocalDate?, givenOn: LocalDate?) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial?.text.orEmpty()) }
    var occasion by rememberSaveable { mutableStateOf(initial?.occasion.orEmpty()) }
    var status by rememberSaveable { mutableStateOf(initial?.status ?: GiftStatus.IDEA) }
    var bought by rememberSaveable { mutableStateOf(initial?.boughtOn?.toString().orEmpty()) }
    var given by rememberSaveable { mutableStateOf(initial?.givenOn?.toString().orEmpty()) }
    var dateError by rememberSaveable { mutableStateOf<String?>(null) }
    var hint by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var confirming by rememberSaveable { mutableStateOf(false) }

    if (givenBefore != null) {
        LaunchedEffect(Unit) { hint = givenBefore() }
    }

    fun pickStatus(next: GiftStatus) {
        when (next) {
            GiftStatus.IDEA -> { bought = ""; given = "" }
            GiftStatus.BOUGHT -> { if (bought.isBlank()) bought = today.toString(); given = "" }
            GiftStatus.GIVEN -> if (given.isBlank()) given = today.toString()
        }
        status = next
    }

    if (confirming && onDelete != null) {
        ConfirmDialog(
            title = "Delete this gift?",
            text = "“${initial?.text.orEmpty()}” is removed from this page.",
            confirmText = "Delete",
            onConfirm = { confirming = false; onDelete() },
            onDismiss = { confirming = false },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add a gift idea" else "Edit gift") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hint.isNotEmpty()) {
                    Text(
                        "You've given $personName: ${hint.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Gift") },
                    modifier = Modifier.fillMaxWidth().testTag("gift-text"),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OCCASIONS.forEach { o ->
                        val selected = occasion.trim().equals(o, ignoreCase = true)
                        FilterChip(selected = selected, onClick = { occasion = if (selected) "" else o }, label = { Text(o) })
                    }
                }
                OutlinedTextField(
                    value = occasion,
                    onValueChange = { occasion = it },
                    label = { Text("Occasion (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("gift-occasion"),
                )
                if (initial != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GiftStatus.entries.forEach { s ->
                            FilterChip(selected = status == s, onClick = { pickStatus(s) }, label = { Text(s.label()) })
                        }
                    }
                    if (status != GiftStatus.IDEA) {
                        DateField("Bought on", bought, "gift-bought") { bought = it; dateError = null }
                    }
                    if (status == GiftStatus.GIVEN) {
                        DateField("Given on", given, "gift-given") { given = it; dateError = null }
                    }
                }
                (dateError ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val boughtOn = parseDate(bought)
                val givenOn = parseDate(given)
                if (boughtOn is DateInput.Unreadable || givenOn is DateInput.Unreadable) {
                    dateError = "Write a date like 2026-12-04, or leave it empty if you don't know it."
                } else {
                    onSave(text, occasion.ifBlank { null }, status, boughtOn.dateOrNull(), givenOn.dateOrNull())
                }
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = { confirming = true }, modifier = Modifier.testTag("gift-delete")) { Text("Delete") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun DateField(label: String, value: String, tag: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text("YYYY-MM-DD") },
        supportingText = { Text("Empty if you don't know.") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/** A date field's value: a date, empty ("unknown"), or unreadable. */
private sealed interface DateInput {
    data class Read(val date: LocalDate?) : DateInput
    data object Unreadable : DateInput
}

private fun DateInput.dateOrNull(): LocalDate? = (this as? DateInput.Read)?.date

private fun parseDate(value: String): DateInput {
    val v = value.trim()
    if (v.isEmpty()) return DateInput.Read(null)
    return try {
        DateInput.Read(LocalDate.parse(v))
    } catch (e: IllegalArgumentException) {
        DateInput.Unreadable
    }
}

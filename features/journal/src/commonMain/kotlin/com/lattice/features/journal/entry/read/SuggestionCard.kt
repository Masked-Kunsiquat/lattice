package com.lattice.features.journal.entry.read

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.ai.GroundedSuggestion

/** What the card's buttons do; the read view passes the ViewModel's functions. */
internal class SuggestionCardActions(
    val onSave: (personId: Long, suggestion: GroundedSuggestion, text: String, category: String) -> Unit,
    val onDismiss: (personId: Long, suggestion: GroundedSuggestion) -> Unit,
    val onDismissCard: () -> Unit,
    val onTryAgain: () -> Unit,
)

/**
 * The Find details card. Nothing on it is saved until Save is tapped. [categories] are the
 * category names a row can switch to ("Gift idea" last).
 */
@Composable
internal fun SuggestionCard(
    state: SuggestionCardState,
    categories: List<String>,
    actions: SuggestionCardActions,
    modifier: Modifier = Modifier,
) {
    if (state == SuggestionCardState.Hidden) return
    Card(modifier = modifier.fillMaxWidth().testTag("suggestion-card")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Suggested details", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = actions.onDismissCard,
                    modifier = Modifier.testTag("suggestion-card-dismiss").semantics { contentDescription = "Dismiss suggestions" },
                ) { Text("×") }
            }
            when (state) {
                SuggestionCardState.Hidden -> Unit
                SuggestionCardState.Loading -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Text("Finding details…")
                }
                is SuggestionCardState.Failed -> {
                    Text(state.message, modifier = Modifier.testTag("suggestion-error"))
                    TextButton(onClick = actions.onTryAgain) { Text("Try again") }
                }
                is SuggestionCardState.Ready -> state.perPerson.forEach { group ->
                    key(group.person.id) {
                        Text("Details for ${group.person.displayName}?", style = MaterialTheme.typography.labelLarge)
                        group.items.forEach { item ->
                            key(item.sentenceIndex, item.text) {
                                SuggestionRow(group.person.id, item, categories, actions)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionRow(personId: Long, item: GroundedSuggestion, categories: List<String>, actions: SuggestionCardActions) {
    var category by remember(item) { mutableStateOf(item.category) }
    var editing by remember(item) { mutableStateOf(false) }
    var text by remember(item) { mutableStateOf(item.text) }
    var choosing by remember(item) { mutableStateOf(false) }
    val tag = "suggestion-$personId-${item.sentenceIndex}-${item.text}"
    Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (editing) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().testTag("$tag-field"),
                singleLine = true,
            )
        } else {
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                AssistChip(
                    onClick = { choosing = true },
                    label = { Text(category) },
                    modifier = Modifier.testTag("$tag-category"),
                )
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    categories.forEach { c ->
                        DropdownMenuItem(text = { Text(c) }, onClick = { category = c; choosing = false })
                    }
                }
            }
            TextButton(
                onClick = { actions.onSave(personId, item, text, category) },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag("$tag-save"),
            ) { Text("Save") }
            if (!editing) {
                TextButton(onClick = { editing = true }, modifier = Modifier.testTag("$tag-edit")) { Text("Edit") }
            }
            TextButton(
                onClick = { actions.onDismiss(personId, item) },
                modifier = Modifier.testTag("$tag-dismiss").semantics { contentDescription = "Dismiss" },
            ) { Text("×") }
        }
    }
}

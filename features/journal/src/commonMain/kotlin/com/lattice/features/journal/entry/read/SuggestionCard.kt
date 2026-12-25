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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.lattice.core.ai.GroundedSuggestion
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.text
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.edit
import com.lattice.features.journal.resources.save
import com.lattice.features.journal.resources.suggestion_dismiss
import com.lattice.features.journal.resources.suggestions_dismiss
import com.lattice.features.journal.resources.suggestions_for
import com.lattice.features.journal.resources.suggestions_loading
import com.lattice.features.journal.resources.suggestions_title
import com.lattice.features.journal.resources.try_again
import org.jetbrains.compose.resources.stringResource

/** What the card's buttons do; the read view passes the ViewModel's functions. */
internal class SuggestionCardActions(
    val onSave: (personId: Long, suggestion: GroundedSuggestion, text: String, target: SaveTarget) -> Unit,
    val onDismiss: (personId: Long, suggestion: GroundedSuggestion) -> Unit,
    val onDismissCard: () -> Unit,
    val onTryAgain: () -> Unit,
)

/**
 * The Find details card. Nothing on it is saved until Save is tapped. [targets] are what a row
 * can switch to (the categories, then the gift-idea target).
 */
@Composable
internal fun SuggestionCard(
    state: SuggestionCardState,
    targets: List<SaveTarget>,
    actions: SuggestionCardActions,
    modifier: Modifier = Modifier,
) {
    if (state == SuggestionCardState.Hidden) return
    Card(modifier = modifier.fillMaxWidth().testTag("suggestion-card")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val dismissAll = stringResource(Res.string.suggestions_dismiss)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.suggestions_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = actions.onDismissCard, modifier = Modifier.testTag("suggestion-card-dismiss")) {
                    Icon(LatticeIcons.Close, contentDescription = dismissAll)
                }
            }
            when (state) {
                SuggestionCardState.Hidden -> Unit

                SuggestionCardState.Loading -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Text(stringResource(Res.string.suggestions_loading))
                }

                is SuggestionCardState.Failed -> {
                    Text(state.message.text(), modifier = Modifier.testTag("suggestion-error"))
                    TextButton(onClick = actions.onTryAgain) { Text(stringResource(Res.string.try_again)) }
                }

                is SuggestionCardState.Ready -> state.perPerson.forEach { group ->
                    key(group.person.id) {
                        Text(stringResource(Res.string.suggestions_for, group.person.displayName), style = MaterialTheme.typography.labelLarge)
                        group.items.forEach { item ->
                            key(item.sentenceIndex, item.text) {
                                SuggestionRow(group.person.id, item, state.chosen[group.person.id to item], targets, actions)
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
private fun SuggestionRow(
    personId: Long,
    item: GroundedSuggestion,
    chosen: SaveTarget?,
    targets: List<SaveTarget>,
    actions: SuggestionCardActions,
) {
    // The row's draft survives recreation (rotation): saved per person and suggestion, the target
    // by its key (never the object), and looked up again in [targets].
    var targetKey by rememberSaveable(personId, item) {
        mutableStateOf((chosen ?: defaultTarget(item.category, targets))?.saveKey)
    }
    val target = targetKey?.let { k -> targets.firstOrNull { it.saveKey == k } }
    var editing by rememberSaveable(personId, item) { mutableStateOf(false) }
    var text by rememberSaveable(personId, item) { mutableStateOf(item.text) }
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
                    label = { Text(target?.label ?: item.category) },
                    modifier = Modifier.testTag("$tag-category"),
                )
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    targets.forEach { t ->
                        DropdownMenuItem(text = { Text(t.label) }, onClick = {
                            targetKey = t.saveKey
                            choosing = false
                        })
                    }
                }
            }
            TextButton(
                onClick = { target?.let { actions.onSave(personId, item, text, it) } },
                enabled = text.isNotBlank() && target != null,
                modifier = Modifier.testTag("$tag-save"),
            ) { Text(stringResource(Res.string.save)) }
            if (!editing) {
                TextButton(onClick = { editing = true }, modifier = Modifier.testTag("$tag-edit")) { Text(stringResource(Res.string.edit)) }
            }
            val dismissOne = stringResource(Res.string.suggestion_dismiss)
            IconButton(onClick = { actions.onDismiss(personId, item) }, modifier = Modifier.testTag("$tag-dismiss")) {
                Icon(LatticeIcons.Close, contentDescription = dismissOne)
            }
        }
    }
}

/** A [SaveTarget] as a saveable value: the category id (positive), or -1 for the gift target. */
private val SaveTarget.saveKey: Long
    get() = when (this) {
        is SaveTarget.Category -> id
        SaveTarget.GiftIdea -> -1L
    }

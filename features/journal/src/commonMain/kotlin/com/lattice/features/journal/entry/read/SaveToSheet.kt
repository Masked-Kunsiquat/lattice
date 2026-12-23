package com.lattice.features.journal.entry.read

import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lattice.core.ai.GIFT_IDEA
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.model.PersonSummary
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.filter_person
import com.lattice.features.journal.resources.save
import com.lattice.features.journal.resources.save_to
import com.lattice.features.journal.resources.save_to_category
import com.lattice.features.journal.resources.save_to_no_people
import com.lattice.features.journal.resources.save_to_text
import org.jetbrains.compose.resources.stringResource

/** The gift-idea choice's key in the sheet's saved state (category ids are positive). */
private const val GIFT_KEY = -1L

/**
 * "Save to…": [initialText] (the [sentence] as the entry shows it) in an editable field (so it can be
 * trimmed), then a person ([people]
 * already ordered: the entry's people first), then a category ([categories] plus "Gift idea").
 * Save is enabled once the text is not blank and a person and a category are chosen.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SaveToSheet(
    /** The raw sentence: the sheet's identity, and the save's (two sentences may show alike). */
    sentence: String,
    initialText: String,
    people: List<PersonSummary>,
    categories: List<DetailCategory>,
    /** Whether a save for this sentence and [personId] is still writing (perhaps from an earlier sheet). */
    isSaving: (personId: Long) -> Boolean,
    /** [done] reports whether it was saved; Save stays disabled until then, so it cannot save twice. */
    onSave: (personId: Long, target: SaveTarget, text: String, done: (saved: Boolean) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable(sentence) { mutableStateOf(initialText) }
    var personId by rememberSaveable(sentence) { mutableStateOf<Long?>(null) }
    var categoryKey by rememberSaveable(sentence) { mutableStateOf<Long?>(null) }
    val target: SaveTarget? = when (val key = categoryKey) {
        null -> null
        GIFT_KEY -> SaveTarget.GiftIdea
        else -> categories.firstOrNull { it.id == key }?.let { SaveTarget.Category(it.id, it.name) }
    }
    val person = personId?.takeIf { id -> people.any { it.id == id } }
    var pending by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(Res.string.save_to), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(Res.string.save_to_text)) },
                modifier = Modifier.fillMaxWidth().testTag("save-to-text"),
            )

            Text(stringResource(Res.string.filter_person), style = MaterialTheme.typography.labelLarge)
            if (people.isEmpty()) {
                Text(stringResource(Res.string.save_to_no_people), style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                people.forEach { p ->
                    FilterChip(
                        selected = person == p.id,
                        onClick = { personId = p.id },
                        label = { Text(p.displayName) },
                        modifier = Modifier.testTag("save-person-${p.id}"),
                    )
                }
            }

            Text(stringResource(Res.string.save_to_category), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.forEach { c ->
                    FilterChip(
                        selected = categoryKey == c.id,
                        onClick = { categoryKey = c.id },
                        label = { Text(c.name) },
                        modifier = Modifier.testTag("save-category-${c.id}"),
                    )
                }
                FilterChip(
                    selected = categoryKey == GIFT_KEY,
                    onClick = { categoryKey = GIFT_KEY },
                    label = { Text(GIFT_IDEA) },
                    modifier = Modifier.testTag("save-category-gift"),
                )
            }

            Button(
                onClick = {
                    if (person != null && target != null) {
                        pending = true
                        onSave(person, target, text.trim()) { pending = false }
                    }
                },
                enabled = person != null && target != null && text.isNotBlank() && !pending && !isSaving(person),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("save-to-confirm"),
            ) { Text(stringResource(Res.string.save)) }
        }
    }
}

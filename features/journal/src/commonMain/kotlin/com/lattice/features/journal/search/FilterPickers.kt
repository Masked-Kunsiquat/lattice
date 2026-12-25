package com.lattice.features.journal.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.search.MoodRange
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.components.EmptyState
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.cancel
import com.lattice.features.journal.resources.filter_dates
import com.lattice.features.journal.resources.filter_kind
import com.lattice.features.journal.resources.filter_mood
import com.lattice.features.journal.resources.filter_person
import com.lattice.features.journal.resources.filter_place
import com.lattice.features.journal.resources.kind_check_ins
import com.lattice.features.journal.resources.kind_entries
import com.lattice.features.journal.resources.people_none_to_add
import com.lattice.features.journal.resources.places_none
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** The quick picker [picker] for [state]'s filter; a choice applies it and closes the picker. */
@Composable
internal fun FilterPicker(
    picker: Picker,
    state: SearchUiState,
    today: LocalDate,
    onFilter: (SearchFilter) -> Unit,
    onClose: () -> Unit,
) {
    val f = state.filter
    val pick: (SearchFilter) -> Unit = {
        onFilter(it)
        onClose()
    }
    val (title, choices) = when (picker) {
        Picker.PERSON -> stringResource(Res.string.filter_person) to state.people.sortedBy { it.archived }.filter { p -> f.people.none { it.personId == p.id } }
            .map { p -> p.displayName to { pick(f.copy(people = f.people + PersonFilter(p.id, PersonFilter.How.EITHER))) } }

        Picker.MOOD -> stringResource(Res.string.filter_mood) to emptyList()

        Picker.PLACE -> stringResource(Res.string.filter_place) to
            state.places.filter { it !in f.places }.map { p -> "~$p" to { pick(f.copy(places = f.places + p)) } }

        Picker.KIND -> stringResource(Res.string.filter_kind) to listOf(
            stringResource(Res.string.kind_entries) to { pick(f.copy(kind = EntryKind.ENTRY)) },
            stringResource(Res.string.kind_check_ins) to { pick(f.copy(kind = EntryKind.CHECKIN)) },
        )

        Picker.DATES -> stringResource(Res.string.filter_dates) to datePresets(today).map { (label, range) -> label to { pick(f.copy(dates = range)) } }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            if (picker == Picker.MOOD) {
                MoodFaces(selected = null, onSelect = { face -> pick(f.copy(mood = MoodRange(face, face))) })
            } else if (choices.isEmpty()) {
                EmptyState(if (picker == Picker.PLACE) stringResource(Res.string.places_none) else stringResource(Res.string.people_none_to_add))
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    choices.forEach { (label, onClick) ->
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = Spacing.screen / 2),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(Res.string.cancel)) } },
    )
}

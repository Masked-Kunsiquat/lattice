package com.lattice.features.journal.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.lattice.core.data.mood.EnergyStep
import com.lattice.core.ui.components.MoodFaces
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.energy_high
import com.lattice.features.journal.resources.energy_low
import com.lattice.features.journal.resources.energy_ok
import com.lattice.features.journal.resources.form_energy
import com.lattice.features.journal.resources.form_mood_optional
import com.lattice.features.journal.resources.timeline_how_are_you
import org.jetbrains.compose.resources.stringResource

/** The five faces, and under a chosen one its energy, both optional: a second tap clears either. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MoodCard(state: EntryFormUiState, actions: EntryFormActions) {
    val title = stringResource(if (state.writing) Res.string.form_mood_optional else Res.string.timeline_how_are_you)
    SectionCard(title = title) {
        MoodFaces(selected = state.face, onSelect = actions::selectFace, label = stringResource(Res.string.timeline_how_are_you), dimOthers = true)
        if (state.face != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.item),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag("energy"),
            ) {
                Text(stringResource(Res.string.form_energy), style = MaterialTheme.typography.bodyMedium)
                EnergyStep.entries.forEach { step ->
                    FilterChip(
                        selected = state.energy == step,
                        onClick = { actions.selectEnergy(if (state.energy == step) null else step) },
                        label = { Text(step.label()) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun EnergyStep.label() = when (this) {
    EnergyStep.LOW -> stringResource(Res.string.energy_low)
    EnergyStep.OK -> stringResource(Res.string.energy_ok)
    EnergyStep.HIGH -> stringResource(Res.string.energy_high)
}

package com.lattice.features.settings.faces

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.mood.Face
import com.lattice.core.data.mood.MoodFaceStyle
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.components.face.MoodFace
import com.lattice.core.ui.text.resolve
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.mood_faces_about
import com.lattice.features.settings.resources.mood_faces_emoji
import com.lattice.features.settings.resources.mood_faces_line
import com.lattice.features.settings.resources.mood_faces_round
import com.lattice.features.settings.resources.mood_faces_shapes
import com.lattice.features.settings.resources.mood_faces_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun MoodFacesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MoodFacesViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val m = state.message ?: return@LaunchedEffect
        // Acknowledge only once shown: clearing first would change this key and cancel the snackbar.
        snackbar.showSnackbar(m.resolve())
        viewModel.messageShown()
    }
    MoodFacesContent(state, viewModel, onBack, modifier, snackbar)
}

/** The page: one card, a radio row per style, each with its name and the five faces drawn in that style. */
@Composable
internal fun MoodFacesContent(
    state: MoodFacesUiState,
    actions: MoodFacesActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.mood_faces_title),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.screen),
        ) {
            Text(stringResource(Res.string.mood_faces_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SectionCard(title = null) {
                for (style in MoodFaceStyle.entries) {
                    StyleRow(style, selected = state.selected == style, enabled = state.selected != null) {
                        actions.choose(style)
                    }
                }
            }
        }
    }
}

/** One radio row: it reads as its name and whether it is chosen; the faces are decoration. */
@Composable
private fun StyleRow(style: MoodFaceStyle, selected: Boolean, enabled: Boolean, onChoose: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("mood-faces-${style.name.lowercase()}")
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onChoose)
            .padding(vertical = Spacing.tight),
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
            Text(style.label(), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (face in Face.entries) MoodFace(face, FACE_SIZE, style = style)
            }
        }
    }
}

private val FACE_SIZE = 40.dp

/** The style's name, as the page and the Settings home say it. */
@Composable
internal fun MoodFaceStyle.label(): String = stringResource(
    when (this) {
        MoodFaceStyle.SHAPES -> Res.string.mood_faces_shapes
        MoodFaceStyle.ROUND -> Res.string.mood_faces_round
        MoodFaceStyle.LINE -> Res.string.mood_faces_line
        MoodFaceStyle.EMOJI -> Res.string.mood_faces_emoji
    },
)

package com.lattice.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.components.StatusLine
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.resources.suggestions_about
import com.lattice.core.ui.text.resolve
import com.lattice.core.ui.text.text
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.retry
import com.lattice.features.settings.resources.suggestions_load_error
import com.lattice.features.settings.resources.suggestions_switch
import com.lattice.features.settings.resources.suggestions_title
import com.lattice.features.settings.resources.try_again
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun SuggestionsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SuggestionsViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val m = state.message ?: return@LaunchedEffect
        // Acknowledge only once shown: clearing first would change this key and cancel the snackbar.
        snackbar.showSnackbar(m.resolve())
        viewModel.messageShown()
    }
    SuggestionsContent(state, viewModel, onBack, modifier, snackbar)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuggestionsContent(
    state: SuggestionsUiState,
    actions: SuggestionsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.suggestions_title),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (state.loadError) {
            Column(
                modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp).testTag("suggestions-load-error"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(Res.string.suggestions_load_error), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = actions::retryLoad) { Text(stringResource(Res.string.retry)) }
            }
            return@SubPageScaffold
        }
        // No switch until the stored value is in: a default "off" could be toggled by mistake.
        if (!state.loaded) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.testTag("suggestions-loading"))
            }
            return@SubPageScaffold
        }
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        ) {
            SectionCard(title = null) {
                // One toggleable row: the label and the switch are a single accessibility node.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = state.enabled, role = Role.Switch, onValueChange = actions::setEnabled)
                        .testTag("suggestions-switch"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.item),
                ) {
                    Text(
                        stringResource(Res.string.suggestions_switch),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = state.enabled, onCheckedChange = null)
                }
                Text(
                    stringResource(Res.string.suggestions_about),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.status?.let {
                    StatusLine(it.kind, it.text.text(), Modifier.testTag("nano-status"))
                    if (it is NanoStatus.Failed) {
                        OutlinedButton(onClick = actions::retrySetup, modifier = Modifier.testTag("nano-retry")) { Text(stringResource(Res.string.try_again)) }
                    }
                }
            }
        }
    }
}

/** How a status line shows each Nano state: setting up is working, a phone without it needs attention. */
private val NanoStatus.kind: StatusKind
    get() = when (this) {
        NanoStatus.Checking, is NanoStatus.Downloading -> StatusKind.Working
        NanoStatus.Ready -> StatusKind.Good
        NanoStatus.NotSupported -> StatusKind.Attention
        is NanoStatus.Failed -> StatusKind.Problem
    }

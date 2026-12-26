package com.lattice.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.StatusKind
import com.lattice.core.ui.components.StatusLine
import com.lattice.core.ui.text.formatShortDate
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.arrived_empty
import com.lattice.features.settings.resources.arrived_empty_confirm
import com.lattice.features.settings.resources.arrived_empty_failed
import com.lattice.features.settings.resources.arrived_empty_text
import com.lattice.features.settings.resources.arrived_empty_title
import com.lattice.features.settings.resources.arrived_encryption
import com.lattice.features.settings.resources.arrived_no_photos
import com.lattice.features.settings.resources.arrived_open
import com.lattice.features.settings.resources.arrived_text
import com.lattice.features.settings.resources.arrived_text_day
import com.lattice.features.settings.resources.arrived_title
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** The first page on a phone a backup came along to (#195). [onDone] once nothing waits any more. */
@Composable
internal fun ArrivedBackupScreen(phoneBackup: PhoneBackup?, today: LocalDate, onOpen: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val state = phoneBackup?.state?.collectAsStateWithLifecycle()?.value
    val copy = state?.arrived
    if (copy == null || !state.asks) {
        LaunchedEffect(Unit) { onDone() }
        return
    }
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    ArrivedBackupContent(
        copy = copy,
        today = today,
        failed = failed,
        onOpen = onOpen,
        onStartEmpty = {
            scope.launch {
                failed = try {
                    phoneBackup.decline()
                    false
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    true
                }
            }
        },
        modifier = modifier,
    )
}

@Composable
internal fun ArrivedBackupContent(
    copy: PhoneCopy,
    today: LocalDate,
    failed: Boolean,
    onOpen: () -> Unit,
    onStartEmpty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var asking by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.screen),
        verticalArrangement = Arrangement.spacedBy(Spacing.screen, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(Res.string.arrived_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(
            copy.day?.let { stringResource(Res.string.arrived_text_day, formatShortDate(it, today)) } ?: stringResource(Res.string.arrived_text),
            textAlign = TextAlign.Center,
        )
        if (!copy.photos) StatusLine(StatusKind.Attention, stringResource(Res.string.arrived_no_photos))
        Column(Modifier.widthIn(max = 400.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth()) { Text(stringResource(Res.string.arrived_open)) }
            TextButton(onClick = { asking = true }) { Text(stringResource(Res.string.arrived_empty)) }
        }
        if (failed) StatusLine(StatusKind.Problem, stringResource(Res.string.arrived_empty_failed))
        Text(
            stringResource(Res.string.arrived_encryption),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
    if (asking) {
        ConfirmDialog(
            title = stringResource(Res.string.arrived_empty_title),
            text = stringResource(Res.string.arrived_empty_text),
            confirmText = stringResource(Res.string.arrived_empty_confirm),
            onConfirm = {
                asking = false
                onStartEmpty()
            },
            onDismiss = { asking = false },
        )
    }
}

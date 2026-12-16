package com.lattice.recovery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.lattice.R
import androidx.compose.ui.unit.dp
import com.lattice.core.ui.theme.LatticeTheme

/**
 * Shown instead of the app when the database cannot be opened with this device's key: the key is
 * lost (after a device transfer or restore) or does not match. "Try again" ([onTryAgain]) restarts
 * the app, for a passing Keystore failure. "Start fresh" is confirmed first; [onStartFresh] returns
 * false if it failed, in which case the screen stays and says so.
 */
@Composable
fun KeyLostScreen(onTryAgain: () -> Unit, onStartFresh: () -> Boolean) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    LatticeTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.safeDrawingPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.key_lost_title), style = MaterialTheme.typography.headlineSmall)
                Text(
                    stringResource(R.string.key_lost_explainer),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(R.string.key_lost_start_fresh_hint),
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (failed) {
                    Text(
                        stringResource(R.string.key_lost_start_fresh_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Button(
                    onClick = onTryAgain,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.key_lost_try_again)) }
                OutlinedButton(
                    onClick = { confirm = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.key_lost_start_fresh)) }
            }
        }
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text(stringResource(R.string.key_lost_confirm_title)) },
                text = {
                    Text(stringResource(R.string.key_lost_confirm_text))
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = false
                        failed = !onStartFresh()
                    }) { Text(stringResource(R.string.key_lost_start_fresh)) }
                },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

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
                Text("Can't open your journal", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Lattice can't open your journal on this device. Its encryption key is missing " +
                        "or doesn't match. This happens after moving to a new phone or restoring the " +
                        "device. If you haven't done either, try again first.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    "You can also start fresh and then import a backup or export file from " +
                        "Settings → Data. Your old journal is set aside on this device, not deleted.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (failed) {
                    Text(
                        "Couldn't start fresh. Please try again.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Button(
                    onClick = onTryAgain,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text("Try again") }
                OutlinedButton(
                    onClick = { confirm = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text("Start fresh") }
            }
        }
        if (confirm) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("Start fresh?") },
                text = {
                    Text(
                        "Lattice will open with an empty journal. The old journal and its key are set " +
                            "aside on this device, not deleted.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = false
                        failed = !onStartFresh()
                    }) { Text("Start fresh") }
                },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
            )
        }
    }
}

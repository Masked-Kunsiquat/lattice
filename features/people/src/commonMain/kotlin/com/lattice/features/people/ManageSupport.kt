package com.lattice.features.people

import com.lattice.core.ui.text.UiText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.text.refusalText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.cancel
import com.lattice.features.people.resources.name
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.people.resources.save

/**
 * Runs [step]; a failure becomes [message] (a validation error's own words, else [fallback]).
 * [onDone] runs only on success. Shared by the categories and labels screens.
 */
internal fun ViewModel.performStep(
    message: MutableStateFlow<UiText?>,
    fallback: UiText,
    onDone: () -> Unit,
    step: suspend () -> DataResult<*>,
) {
    viewModelScope.launch {
        val result = step()
        if (result is DataResult.Error) {
            message.value = result.throwable.refusalText(fallback)
        } else {
            onDone()
        }
    }
}

/** Adds or renames a category or label. [error] is the ViewModel's message, shown in place. */
@Composable
internal fun NameDialog(
    title: String,
    initial: String,
    error: String?,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(Res.string.name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("name-field"),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name) }, modifier = Modifier.testTag("name-save")) { Text(stringResource(Res.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/**
 * Carries "the save started from dialog N has finished" from a save to its page. The screen's
 * ViewModel owns it, so it outlives a rotation: the rebuilt page still closes the dialog the save
 * came from, and only while that dialog is still the one open (the page's dialog token is saveable).
 * Every finished token is kept until the page uses it, so saves that finish out of order (or
 * several during one rotation) are not lost; tokens only grow, so older ones never match again.
 */
class DialogSaves {
    private val finished = MutableStateFlow<Set<Int>>(emptySet())
    val done: StateFlow<Set<Int>> = finished.asStateFlow()

    private val running = MutableStateFlow<Set<Int>>(emptySet())

    /**
     * The dialogs whose save is still running: each waits, Save included, until it answers (#139).
     * An Add the ViewModel ignores (another Add from a dialog already closed is still writing)
     * never answers, so that dialog waits until Cancel; it takes a second Add inside one write.
     */
    val saving: StateFlow<Set<Int>> = running.asStateFlow()

    fun start(token: Int) {
        running.update { it + token }
    }

    fun finish(token: Int) {
        running.update { it - token }
        finished.update { it + token }
    }

    /** A save failed (the page shows its message): every dialog may try again. */
    fun failed() {
        running.value = emptySet()
    }

    /** Drops [token] and every older one: they belong to dialogs that are gone. */
    fun consumeUpTo(token: Int) {
        finished.update { set -> set.filterTo(HashSet()) { it > token } }
    }
}

/** Calls [close] when [saves] reports that the save from the dialog with [token] has finished. */
@Composable
internal fun CloseOnSave(saves: DialogSaves, token: Int, close: () -> Unit) {
    val done by saves.done.collectAsState()
    LaunchedEffect(done, token) {
        if (token in done) {
            saves.consumeUpTo(token)
            close()
        }
    }
}

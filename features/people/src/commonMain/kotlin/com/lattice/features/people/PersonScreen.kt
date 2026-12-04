package com.lattice.features.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.mood.Face
import com.lattice.core.data.model.PersonPage
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.ui.components.emoji
import org.koin.compose.viewmodel.koinViewModel

/** A person's page. Leaves through [onBack] when the person is deleted. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonScreen(
    id: Long,
    onOpenEntry: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PersonViewModel = koinViewModel(key = "person-$id"),
) {
    LaunchedEffect(id) { viewModel.open(id) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val editError by viewModel.editError.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); viewModel.clearMessage() }
    }
    val page = state.page
    LaunchedEffect(state.loaded, page == null) { if (state.loaded && page == null) onBack() }

    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(page?.person?.displayName.orEmpty()) },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
                actions = {
                    if (page != null) {
                        TextButton(onClick = { menuOpen = true }) { Text("\u22EE") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Edit") }, onClick = {
                                menuOpen = false; viewModel.clearEditError(); editing = true
                            })
                            DropdownMenuItem(
                                text = { Text(if (page.person.archived) "Unarchive" else "Archive") },
                                onClick = { menuOpen = false; viewModel.setArchived(!page.person.archived) },
                            )
                            DropdownMenuItem(text = { Text("Delete") }, onClick = { menuOpen = false; confirmDelete = true })
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (page != null) {
            val items = if (tab == 0) page.withHistory else page.mentionedIn
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "header") { Header(page) }
                item(key = "tabs") {
                    TabRow(selectedTabIndex = tab) {
                        Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("With (${page.withHistory.size})") })
                        Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Mentioned (${page.mentionedIn.size})") })
                    }
                }
                if (items.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            if (tab == 0) "No check-ins with them yet." else "Not mentioned in any entry yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(items, key = { "${tab}-${it.id}" }) { ItemRow(it) { onOpenEntry(it.id) } }
            }
        }
    }

    if (editing && page != null) {
        PersonEditDialog(
            title = "Edit person",
            initialName = page.person.displayName,
            initialHandle = page.handles.firstOrNull()?.handle.orEmpty(),
            error = editError,
            onChange = viewModel::clearEditError,
            onSave = { name, handle -> viewModel.save(name, handle) { editing = false } },
            onDismiss = { editing = false },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${page?.person?.displayName.orEmpty()}?") },
            text = { Text("Their entries are kept. Their @handle stays in the text, but it will no longer link to anyone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Header(page: PersonPage) {
    val primary = page.handles.firstOrNull()
    val aliases = page.handles.filter { !it.isPrimary }
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(page.person.displayName, style = MaterialTheme.typography.headlineSmall)
        primary?.let { Text("@${it.handle}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
        if (aliases.isNotEmpty()) {
            Text(
                "also " + aliases.joinToString(", ") { "@${it.handle}" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            page.lastWith?.let { "Last with: ${formatDate(it)}" } ?: "No check-ins with them yet",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (page.person.archived) {
            Text("Archived", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ItemRow(item: TimelineItem, onClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(formatDate(item.localDate), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            item.mood?.let { Text(Face.nearest(it.valence).emoji()) }
        }
        if (item.text.isNotBlank()) Text(item.text, style = MaterialTheme.typography.bodyLarge, maxLines = 3)
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
    }
}

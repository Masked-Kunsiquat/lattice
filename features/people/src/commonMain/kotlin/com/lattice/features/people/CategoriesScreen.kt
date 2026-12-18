package com.lattice.features.people

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.lattice.core.ui.components.AddButton
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.features.people.resources.people_could_not_save
import com.lattice.features.people.resources.people_could_not_delete
import com.lattice.core.ui.text.uiText
import org.jetbrains.compose.resources.getString
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.SubPageScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.categories_add
import com.lattice.features.people.resources.categories_add_button
import com.lattice.features.people.resources.categories_count_failed
import com.lattice.features.people.resources.categories_delete_empty
import com.lattice.features.people.resources.categories_delete_text
import com.lattice.features.people.resources.categories_delete_title
import com.lattice.features.people.resources.categories_delete_title_empty
import com.lattice.features.people.resources.categories_hidden
import com.lattice.features.people.resources.categories_hidden_hint
import com.lattice.features.people.resources.categories_hide
import com.lattice.features.people.resources.categories_rename
import com.lattice.features.people.resources.categories_show
import com.lattice.features.people.resources.categories_title
import com.lattice.features.people.resources.delete
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.people.resources.move_down
import com.lattice.features.people.resources.move_up
import com.lattice.features.people.resources.rename

/** What the categories screen can do. [CategoriesViewModel] implements it; tests pass a fake. */
interface CategoriesActions {
    fun add(name: String, onDone: () -> Unit = {})
    fun rename(id: Long, name: String, onDone: () -> Unit = {})
    fun setHidden(id: Long, hidden: Boolean)

    /** Moves the category to [toIndex] in the list. */
    fun move(id: Long, toIndex: Int)

    /** Only for a custom category; its details go with it. */
    fun delete(id: Long)

    /** How many details (across everyone) are in the category, for the delete confirmation. */
    suspend fun detailCount(id: Long): DataResult<Int>
}

class CategoriesViewModel(private val memory: PersonMemoryRepository) : ViewModel(), CategoriesActions {
    /** Survives a rotation, so a save that finishes after it still closes its dialog. */
    val dialogSaves = DialogSaves()

    /** Every category, hidden ones included, in order. */
    val categories: StateFlow<List<DetailCategory>> = memory.categories()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    fun clearMessage() {
        _message.value = null
    }

    override fun add(name: String, onDone: () -> Unit) = performStep(_message, uiText(Res.string.people_could_not_save), onDone) { memory.addCategory(name) }

    override fun rename(id: Long, name: String, onDone: () -> Unit) =
        performStep(_message, uiText(Res.string.people_could_not_save), onDone) { memory.renameCategory(id, name) }

    override fun setHidden(id: Long, hidden: Boolean) =
        performStep(_message, uiText(Res.string.people_could_not_save), {}) { memory.setCategoryHidden(id, hidden) }

    override fun move(id: Long, toIndex: Int) = performStep(_message, uiText(Res.string.people_could_not_save), {}) { memory.moveCategory(id, toIndex) }

    override fun delete(id: Long) = performStep(_message, uiText(Res.string.people_could_not_delete), {}) { memory.deleteCategory(id) }

    override suspend fun detailCount(id: Long): DataResult<Int> = memory.detailCount(id)
}

private sealed interface CategoryDialog {
    data object Add : CategoryDialog
    data class Rename(val category: DetailCategory) : CategoryDialog
    data class Delete(val category: DetailCategory, val details: Int) : CategoryDialog
}

/** Keeps the open dialog across rotation as its kind and category id (looked up again on restore). */
private fun categoryDialogSaver(categories: List<DetailCategory>): Saver<CategoryDialog?, Any> = Saver(
    save = { d ->
        when (d) {
            null -> null
            CategoryDialog.Add -> arrayListOf<Any>("Add")
            is CategoryDialog.Rename -> arrayListOf<Any>("Rename", d.category.id)
            is CategoryDialog.Delete -> arrayListOf<Any>("Delete", d.category.id, d.details)
        }
    },
    restore = { saved ->
        val parts = saved as List<*>
        val category = categories.firstOrNull { it.id == parts.getOrNull(1) as? Long }
        when (parts.firstOrNull()) {
            "Add" -> CategoryDialog.Add
            "Rename" -> category?.let { CategoryDialog.Rename(it) }
            "Delete" -> category?.let { CategoryDialog.Delete(it, parts[2] as Int) }
            else -> null
        }
    },
)

@Composable
fun CategoriesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CategoriesViewModel = koinViewModel(),
) {
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    CategoriesContent(categories, viewModel, message, viewModel::clearMessage, onBack, modifier, viewModel.dialogSaves)
}

/**
 * The detail categories, in order: move up and down, hide or show, rename, and delete (custom
 * ones only; built-ins can be hidden instead). Deleting asks first, with the count of details
 * that go with it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesContent(
    categories: List<DetailCategory>,
    actions: CategoriesActions,
    message: UiText?,
    onMessageShown: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    dialogSaves: DialogSaves = remember { DialogSaves() },
) {
    val messageText = message?.text()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var dialog by rememberSaveable(stateSaver = categoryDialogSaver(categories)) { mutableStateOf<CategoryDialog?>(null) }

    LaunchedEffect(messageText, dialog == null) {
        if (messageText != null && dialog == null) {
            snackbar.showSnackbar(messageText)
            onMessageShown()
        }
    }

    // Bumped every time a dialog opens or closes, so a save that finishes late can tell whether
    // the dialog that started it is still the one on screen.
    var dialogToken by rememberSaveable { mutableIntStateOf(0) }

    fun open(next: CategoryDialog) {
        onMessageShown()
        dialogToken++
        dialog = next
    }

    fun close() {
        dialogToken++
        dialog = null
        onMessageShown()
    }

    /**
     * Closes the dialog open right now when its save finishes; a no-op once that dialog is gone or
     * replaced. It goes through [dialogSaves] (owned by the ViewModel), so it still reaches the
     * dialog after a rotation rebuilt the screen.
     */
    fun closer(): () -> Unit {
        val started = dialogToken
        return { dialogSaves.finish(started) }
    }
    CloseOnSave(dialogSaves, dialogToken) { close() }

    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.categories_title),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding).fillMaxSize()) {
            item(key = "intro") {
                Text(
                    stringResource(Res.string.categories_hidden_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            itemsIndexed(categories, key = { _, c -> c.id }) { index, category ->
                CategoryRow(
                    category = category,
                    canMoveUp = index > 0,
                    canMoveDown = index < categories.lastIndex,
                    onMove = { delta -> actions.move(category.id, index + delta) },
                    onToggleHidden = { actions.setHidden(category.id, !category.hidden) },
                    onRename = { open(CategoryDialog.Rename(category)) },
                    onDelete = {
                        scope.launch {
                            when (val count = actions.detailCount(category.id)) {
                                // An unknown count must not read as "no details": say so and stop.
                                is DataResult.Success -> open(CategoryDialog.Delete(category, count.data))
                                else -> snackbar.showSnackbar(getString(Res.string.categories_count_failed, category.name))
                            }
                        }
                    },
                )
            }
            item(key = "add") {
                AddButton(
                    stringResource(Res.string.categories_add_button),
                    onClick = { open(CategoryDialog.Add) },
                    modifier = Modifier.testTag("categories-add").padding(horizontal = 4.dp),
                )
            }
        }
    }

    when (val d = dialog) {
        null -> Unit
        CategoryDialog.Add -> NameDialog(
            title = stringResource(Res.string.categories_add),
            initial = "",
            error = messageText,
            onSave = { name -> actions.add(name, closer()) },
            onDismiss = ::close,
        )
        is CategoryDialog.Rename -> NameDialog(
            title = stringResource(Res.string.categories_rename),
            initial = d.category.name,
            error = messageText,
            onSave = { name -> actions.rename(d.category.id, name, closer()) },
            onDismiss = ::close,
        )
        is CategoryDialog.Delete -> ConfirmDialog(
            title = deleteCategoryTitle(d.category.name, d.details),
            text = if (d.details > 0) {
                stringResource(Res.string.categories_delete_text)
            } else {
                stringResource(Res.string.categories_delete_empty)
            },
            confirmText = stringResource(Res.string.delete),
            onConfirm = { actions.delete(d.category.id); close() },
            onDismiss = ::close,
        )
    }
}

/** `Delete "Hobbies" and its 2 details?`, or `Delete "Pets"?` when it is empty. */
@Composable
internal fun deleteCategoryTitle(name: String, details: Int): String =
    if (details == 0) {
        stringResource(Res.string.categories_delete_title_empty, name)
    } else {
        pluralStringResource(Res.plurals.categories_delete_title, details, name, details)
    }

@Composable
private fun CategoryRow(
    category: DetailCategory,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onToggleHidden: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val id = category.id
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            category.name + if (category.hidden) " " + stringResource(Res.string.categories_hidden) else "",
            style = MaterialTheme.typography.bodyLarge,
            color = if (category.hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("category-$id"),
        )
        Row {
            if (canMoveUp) IconButton(onClick = { onMove(-1) }, modifier = Modifier.testTag("category-up-$id")) { Icon(LatticeIcons.MoveUp, contentDescription = stringResource(Res.string.move_up)) }
            if (canMoveDown) IconButton(onClick = { onMove(1) }, modifier = Modifier.testTag("category-down-$id")) { Icon(LatticeIcons.MoveDown, contentDescription = stringResource(Res.string.move_down)) }
            TextButton(onClick = onToggleHidden, modifier = Modifier.testTag("category-hide-$id")) {
                Text(if (category.hidden) stringResource(Res.string.categories_show) else stringResource(Res.string.categories_hide))
            }
            TextButton(onClick = onRename, modifier = Modifier.testTag("category-rename-$id")) { Text(stringResource(Res.string.rename)) }
            if (category.builtinKey == null) {
                TextButton(onClick = onDelete, modifier = Modifier.testTag("category-delete-$id")) { Text(stringResource(Res.string.delete)) }
            }
        }
        HorizontalDivider()
    }
}

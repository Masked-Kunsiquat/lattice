package com.lattice.features.people

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.components.AddButton
import com.lattice.core.ui.components.CardBottom
import com.lattice.core.ui.components.CardEdge
import com.lattice.core.ui.components.CardTop
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.ReorderMove
import com.lattice.core.ui.components.cardPart
import com.lattice.core.ui.components.rememberReorderState
import com.lattice.core.ui.components.reorderHandle
import com.lattice.core.ui.components.reorderItem
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.text.uiText
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.categories_add
import com.lattice.features.people.resources.categories_add_button
import com.lattice.features.people.resources.categories_builtin_note
import com.lattice.features.people.resources.categories_count_failed
import com.lattice.features.people.resources.categories_delete_empty
import com.lattice.features.people.resources.categories_delete_text
import com.lattice.features.people.resources.categories_delete_title
import com.lattice.features.people.resources.categories_delete_title_empty
import com.lattice.features.people.resources.categories_drag_hint
import com.lattice.features.people.resources.categories_hidden_hint
import com.lattice.features.people.resources.categories_hidden_title
import com.lattice.features.people.resources.categories_hide_action
import com.lattice.features.people.resources.categories_none_shown
import com.lattice.features.people.resources.categories_rename
import com.lattice.features.people.resources.categories_show_action
import com.lattice.features.people.resources.categories_shown_title
import com.lattice.features.people.resources.delete
import com.lattice.features.people.resources.move_down
import com.lattice.features.people.resources.move_up
import com.lattice.features.people.resources.people_could_not_delete
import com.lattice.features.people.resources.people_could_not_save
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What the categories tab can do. [CategoriesViewModel] implements it; tests pass a fake. */
interface CategoriesActions {
    fun add(name: String, onDone: () -> Unit = {})
    fun rename(id: Long, name: String, onDone: () -> Unit = {})
    fun setHidden(id: Long, hidden: Boolean)

    /** Moves the category to [toIndex] in the list; [onFailed] runs if the move could not be saved. */
    fun move(id: Long, toIndex: Int, onFailed: () -> Unit = {})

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

    override fun move(id: Long, toIndex: Int, onFailed: () -> Unit) =
        performStep(_message, uiText(Res.string.people_could_not_save), {}, onFailed) { memory.moveCategory(id, toIndex) }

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

/**
 * The categories tab (#170): "On person pages" (the shown categories in order: drag ≡ to reorder,
 * ⊖ hides; TalkBack has Move up and Move down) and, when some are hidden, "Hidden" (⊕ shows).
 * A hidden category keeps its place in the order. A tap opens the rename dialog, which explains a
 * built-in or offers Delete for your own: it closes first, checks how many details go with the
 * category, then asks. [snackbar] is the screen's, for messages while no dialog is open.
 */
@Composable
fun CategoriesContent(
    categories: List<DetailCategory>,
    actions: CategoriesActions,
    message: UiText?,
    onMessageShown: () -> Unit,
    snackbar: SnackbarHostState,
    modifier: Modifier = Modifier,
    dialogSaves: DialogSaves = remember { DialogSaves() },
) {
    val messageText = message?.text()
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

    /** Asks how many details go with [category], then confirms; an unknown count must not read as "no details". */
    fun requestDelete(category: DetailCategory) {
        scope.launch {
            when (val count = actions.detailCount(category.id)) {
                is DataResult.Success -> open(CategoryDialog.Delete(category, count.data))
                else -> snackbar.showSnackbar(getString(Res.string.categories_count_failed, category.name))
            }
        }
    }

    val byId = categories.associateBy { it.id }
    val storedShown = categories.filter { !it.hidden }.map { it.id }
    val hidden = categories.filter { it.hidden }
    // A dropped order shows until the list changes (the move saved) or the move reports it failed;
    // every failure clears it, even one whose message repeats the last (CodeRabbit, #182).
    var pendingOrder by remember { mutableStateOf<List<Long>?>(null) }
    LaunchedEffect(categories) { pendingOrder = null }
    val baseline = pendingOrder?.takeIf { it.toSet() == storedShown.toSet() } ?: storedShown

    val listState = rememberLazyListState()
    val reorder = rememberReorderState<Long>(listState)
    // A drag's indices are into the order it started from: when that order changes mid-drag (a hide
    // finished, a save landed or failed), the drag is dropped rather than saved against another list.
    // The effect runs after this composition, so until then a drag's order is used only while it
    // holds the same rows: a row hidden mid-drag would otherwise be in both cards, one key twice.
    LaunchedEffect(baseline) { reorder.cancel() }
    val shownIds = reorder.order?.takeIf { it.toSet() == baseline.toSet() } ?: baseline

    fun saveOrder(newOrder: List<Long>, id: Long) {
        // One move at a time: a second one before the first settles would be checked against the
        // stored order the first is still changing.
        if (pendingOrder != null) return
        val toIndex = fullIndexForShownMove(categories, newOrder, id) ?: return
        pendingOrder = newOrder
        actions.move(id, toIndex, onFailed = { pendingOrder = null })
    }

    fun onDrop(move: ReorderMove<Long>) = saveOrder(baseline.moved(move.from, move.to), move.key)

    val moveUp = stringResource(Res.string.move_up)
    val moveDown = stringResource(Res.string.move_down)

    LazyColumn(modifier = modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(Spacing.screen)) {
        item(key = "shown-top") { CardTop(stringResource(Res.string.categories_shown_title), stringResource(Res.string.categories_drag_hint)) }
        if (shownIds.isEmpty()) {
            item(key = "shown-none") {
                Text(
                    stringResource(Res.string.categories_none_shown),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().cardPart(CardEdge.Middle).padding(horizontal = Spacing.screen, vertical = Spacing.item),
                )
            }
        }
        items(shownIds.mapNotNull { byId[it] }, key = { it.id }) { category ->
            val id = category.id
            val index = shownIds.indexOf(id)
            val talkBackMoves = listOfNotNull(
                if (index > 0) {
                    CustomAccessibilityAction(moveUp) {
                        saveOrder(baseline.moved(index, index - 1), id)
                        true
                    }
                } else {
                    null
                },
                if (index < shownIds.lastIndex) {
                    CustomAccessibilityAction(moveDown) {
                        saveOrder(baseline.moved(index, index + 1), id)
                        true
                    }
                } else {
                    null
                },
            )
            OrganizeRow(
                category.name,
                builtIn = category.builtinKey != null,
                tag = "category-$id",
                onEdit = { open(CategoryDialog.Rename(category)) },
                modifier = reorderItem(reorder, id),
                actions = talkBackMoves,
            ) {
                IconButton(onClick = { actions.setHidden(id, true) }, modifier = Modifier.testTag("category-hide-$id")) {
                    Icon(
                        LatticeIcons.CircleMinus,
                        contentDescription = stringResource(Res.string.categories_hide_action, category.name),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Box(
                    Modifier.size(HandleSize).testTag("category-handle-$id").reorderHandle(reorder, id, baseline, ::onDrop),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(LatticeIcons.DragHandle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item(key = "shown-bottom") { CardBottom() }
        if (hidden.isNotEmpty()) {
            item(key = "hidden-gap") { Spacer(Modifier.height(Spacing.screen)) }
            item(key = "hidden-top") { CardTop(stringResource(Res.string.categories_hidden_title), stringResource(Res.string.categories_hidden_hint)) }
            items(hidden, key = { it.id }) { category ->
                OrganizeRow(category.name, builtIn = category.builtinKey != null, tag = "category-${category.id}", onEdit = {
                    open(CategoryDialog.Rename(category))
                }) {
                    IconButton(onClick = { actions.setHidden(category.id, false) }, modifier = Modifier.testTag("category-hide-${category.id}")) {
                        Icon(
                            LatticeIcons.CirclePlus,
                            contentDescription = stringResource(Res.string.categories_show_action, category.name),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            item(key = "hidden-bottom") { CardBottom() }
        }
        item(key = "add") {
            AddButton(
                stringResource(Res.string.categories_add_button),
                onClick = { open(CategoryDialog.Add) },
                modifier = Modifier.testTag("categories-add").padding(top = Spacing.item),
            )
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

        is CategoryDialog.Rename -> {
            val own = d.category.builtinKey == null
            NameDialog(
                title = stringResource(Res.string.categories_rename),
                initial = d.category.name,
                error = messageText,
                onSave = { name -> actions.rename(d.category.id, name, closer()) },
                onDismiss = ::close,
                builtInNote = if (own) null else stringResource(Res.string.categories_builtin_note),
                onDelete = if (own) {
                    (
                        {
                            close()
                            requestDelete(d.category)
                        }
                        )
                } else {
                    null
                },
                deleteTag = "category-delete-${d.category.id}",
            )
        }

        is CategoryDialog.Delete -> ConfirmDialog(
            title = deleteCategoryTitle(d.category.name, d.details),
            text = if (d.details > 0) {
                stringResource(Res.string.categories_delete_text)
            } else {
                stringResource(Res.string.categories_delete_empty)
            },
            confirmText = stringResource(Res.string.delete),
            onConfirm = {
                actions.delete(d.category.id)
                close()
            },
            onDismiss = ::close,
        )
    }
}

/** A touch target for the ≡ handle. */
private val HandleSize = 48.dp

/** `Delete "Hobbies" and its 2 details?`, or `Delete "Pets"?` when it is empty. */
@Composable
internal fun deleteCategoryTitle(name: String, details: Int): String =
    if (details == 0) {
        stringResource(Res.string.categories_delete_title_empty, name)
    } else {
        pluralStringResource(Res.plurals.categories_delete_title, details, name, details)
    }

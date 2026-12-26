package com.lattice.features.people.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.insights.PersonLine
import com.lattice.core.data.model.Detail
import com.lattice.core.data.model.Gift
import com.lattice.core.data.model.PersonDate
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.components.LocalPersonPhotos
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.photos.LocalPhotoPicker
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.CloseOnSave
import com.lattice.features.people.DialogSaves
import com.lattice.features.people.EditError
import com.lattice.features.people.PersonEditDialog
import com.lattice.features.people.PersonUiState
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.delete
import com.lattice.features.people.resources.detail_add_to
import com.lattice.features.people.resources.detail_edit
import com.lattice.features.people.resources.edit
import com.lattice.features.people.resources.menu_add_gift
import com.lattice.features.people.resources.menu_add_link
import com.lattice.features.people.resources.menu_stay_in_touch
import com.lattice.features.people.resources.person_archive
import com.lattice.features.people.resources.person_delete_text
import com.lattice.features.people.resources.person_delete_title
import com.lattice.features.people.resources.person_edit
import com.lattice.features.people.resources.person_mentioned_empty
import com.lattice.features.people.resources.person_more
import com.lattice.features.people.resources.person_see_all
import com.lattice.features.people.resources.person_tab_mentioned
import com.lattice.features.people.resources.person_tab_with
import com.lattice.features.people.resources.person_unarchive
import com.lattice.features.people.resources.person_with_empty
import com.lattice.features.people.resources.photo_add
import com.lattice.features.people.resources.photo_remove
import com.lattice.features.people.resources.photo_remove_confirm
import com.lattice.features.people.resources.photo_remove_text
import com.lattice.features.people.resources.photo_remove_title
import com.lattice.features.people.resources.photo_replace
import com.lattice.features.people.resources.photo_view
import com.lattice.features.people.resources.unlink
import com.lattice.features.people.resources.unlink_text
import com.lattice.features.people.resources.unlink_title
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * What the person page can do. [PersonViewModel][com.lattice.features.people.PersonViewModel]
 * implements it; tests pass a recording fake. Every failure is reported through the ViewModel's
 * message. A dialog's save answers through `onDone`: `true` when it saved, `false` when it did not
 * (so a dialog stays open on a bad date, say, and only that dialog may try again, #139).
 */
interface PersonActions {
    /** Renames the person and makes [handle] primary. */
    fun save(name: String, handle: String, onDone: (saved: Boolean) -> Unit)
    fun clearEditError()
    fun setArchived(archived: Boolean)

    /** Deletes the person. */
    fun delete()

    fun addDetail(categoryId: Long, text: String, onDone: (saved: Boolean) -> Unit = {})
    fun editDetail(id: Long, text: String, categoryId: Long, onDone: (saved: Boolean) -> Unit = {})
    fun deleteDetail(id: Long)

    fun addDate(label: String, month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?, onDone: (saved: Boolean) -> Unit = {})
    fun editDate(id: Long, label: String, month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?, onDone: (saved: Boolean) -> Unit = {})
    fun deleteDate(id: Long)

    fun addGift(text: String, occasion: String?, onDone: (saved: Boolean) -> Unit = {})

    /** The row dialog's save: text and occasion, then the status, then both dates as shown. */
    fun editGift(
        id: Long,
        text: String,
        occasion: String?,
        status: GiftStatus,
        boughtOn: LocalDate?,
        givenOn: LocalDate?,
        onDone: (saved: Boolean) -> Unit = {},
    )
    fun setGiftStatus(id: Long, status: GiftStatus)
    fun setGiftDate(id: Long, boughtOn: LocalDate?, givenOn: LocalDate?)
    fun deleteGift(id: Long)

    /** Up to three gifts already given to this person, for the add-gift hint. */
    suspend fun givenBefore(): List<String>

    /** Replaces the person's labels with exactly [labelIds]. */
    fun setLabels(labelIds: Set<Long>, onDone: (saved: Boolean) -> Unit = {})

    /** Links [otherId]: [otherIs] is what they are to this person, [personIsToOther] the reverse. */
    fun link(otherId: Long, otherIs: String, personIsToOther: String, onDone: (saved: Boolean) -> Unit = {})
    fun editLink(linkId: Long, otherIs: String, personIsToOther: String, onDone: (saved: Boolean) -> Unit = {})
    fun unlink(linkId: Long)

    /** Every [weeks] weeks (1–52), or null for off. */
    fun setStayInTouch(weeks: Int?, onDone: (saved: Boolean) -> Unit = {})
}

/** The open memory dialog, if any. */
private sealed interface MemoryDialog {
    data class AddDetail(val categoryId: Long) : MemoryDialog
    data class EditDetail(val detail: Detail) : MemoryDialog
    data object AddDate : MemoryDialog
    data class EditDate(val date: PersonDate) : MemoryDialog
    data object AddGift : MemoryDialog
    data class EditGift(val gift: Gift) : MemoryDialog
    data object Labels : MemoryDialog
    data object AddLink : MemoryDialog
    data class EditLink(val link: PersonLinkView) : MemoryDialog
    data class Unlink(val link: PersonLinkView) : MemoryDialog
    data object StayInTouch : MemoryDialog
}

/**
 * Keeps the open dialog across rotation as its kind and row id. On restore the row is looked up in
 * [state] again, so the dialog shows the current row; a row that is gone meanwhile closes it.
 */
private fun memoryDialogSaver(state: PersonUiState): Saver<MemoryDialog?, Any> = Saver(
    save = { d ->
        when (d) {
            null -> null
            is MemoryDialog.AddDetail -> arrayListOf<Any>("AddDetail", d.categoryId)
            is MemoryDialog.EditDetail -> arrayListOf<Any>("EditDetail", d.detail.id)
            MemoryDialog.AddDate -> arrayListOf<Any>("AddDate")
            is MemoryDialog.EditDate -> arrayListOf<Any>("EditDate", d.date.id)
            MemoryDialog.AddGift -> arrayListOf<Any>("AddGift")
            is MemoryDialog.EditGift -> arrayListOf<Any>("EditGift", d.gift.id)
            MemoryDialog.Labels -> arrayListOf<Any>("Labels")
            MemoryDialog.AddLink -> arrayListOf<Any>("AddLink")
            is MemoryDialog.EditLink -> arrayListOf<Any>("EditLink", d.link.linkId)
            is MemoryDialog.Unlink -> arrayListOf<Any>("Unlink", d.link.linkId)
            MemoryDialog.StayInTouch -> arrayListOf<Any>("StayInTouch")
        }
    },
    restore = { saved ->
        val parts = saved as List<*>
        val id = parts.getOrNull(1) as? Long
        val memory = state.memory
        val links = state.relationships?.links.orEmpty()
        when (parts.firstOrNull()) {
            "AddDetail" -> id?.let { MemoryDialog.AddDetail(it) }
            "EditDetail" -> memory?.categories?.flatMap { it.details }?.firstOrNull { it.id == id }?.let { MemoryDialog.EditDetail(it) }
            "AddDate" -> MemoryDialog.AddDate
            "EditDate" -> memory?.dates?.map { it.date }?.firstOrNull { it.id == id }?.let { MemoryDialog.EditDate(it) }
            "AddGift" -> MemoryDialog.AddGift
            "EditGift" -> memory?.let { it.openGifts + it.giftHistory }?.firstOrNull { it.id == id }?.let { MemoryDialog.EditGift(it) }
            "Labels" -> MemoryDialog.Labels
            "AddLink" -> MemoryDialog.AddLink
            "EditLink" -> links.firstOrNull { it.linkId == id }?.let { MemoryDialog.EditLink(it) }
            "Unlink" -> links.firstOrNull { it.linkId == id }?.let { MemoryDialog.Unlink(it) }
            "StayInTouch" -> MemoryDialog.StayInTouch
            else -> null
        }
    },
)

/** How many entries each tab shows before "See all N in search" (#129): the last few times. */
internal const val PREVIEW = 5

/** "See all 56 in search ›": the rest of a tab, in search with the person filter. */
@Composable
private fun SeeAllRow(count: Int, tag: String, onClick: () -> Unit) {
    Row(
        // A button to TalkBack, and a full 48 dp touch target.
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.screen, vertical = Spacing.item),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            pluralStringResource(Res.plurals.person_see_all, count, count),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Icon(LatticeIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

/**
 * The stateless person page (#129): the profile header, the stat tiles, the About card, Gift ideas
 * and Stay in touch (each only when it has something), then the With / Mentioned tabs, each showing
 * its newest [PREVIEW] entries and "See all N in search" ([onSearch]) when there are more.
 * [message] is a failure to show: inside the open dialog if there is one, else as a snackbar;
 * [onMessageShown] clears it. [today] stamps gift dates in the gift dialog as the repository would.
 * [onManageLabels] and [onManageCategories] open the labels and categories screens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonContent(
    state: PersonUiState,
    actions: PersonActions,
    today: LocalDate,
    editError: EditError?,
    message: UiText?,
    onMessageShown: () -> Unit,
    onOpenEntry: (Long) -> Unit,
    onOpenPerson: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onManageLabels: () -> Unit = {},
    onManageCategories: () -> Unit = {},
    dialogSaves: DialogSaves = remember { DialogSaves() },
    moodLine: PersonLine = PersonLine.None,
    onSearch: (SearchFilter) -> Unit = {},
    onViewPhoto: () -> Unit = {},
    onRemovePhoto: () -> Unit = {},
) {
    val messageText = message?.text()
    val page = state.page
    val memory = state.memory
    val relationships = state.relationships
    val snackbar = remember { SnackbarHostState() }

    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmRemovePhoto by rememberSaveable { mutableStateOf(false) }
    // The person's photo and the platform's picker (#128): both come from the app, so no screen's own state carries them.
    val picker = LocalPhotoPicker.current
    val hasPhoto = page != null && LocalPersonPhotos.current.containsKey(page.person.id)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val cardPadding = Modifier.padding(horizontal = Spacing.screen, vertical = Spacing.tight)
    // Saveable (as kind and id), so a rotation keeps the dialog and what was typed in it.
    var dialog by rememberSaveable(stateSaver = memoryDialogSaver(state)) { mutableStateOf<MemoryDialog?>(null) }

    LaunchedEffect(messageText, dialog == null) {
        if (messageText != null && dialog == null) {
            snackbar.showSnackbar(messageText)
            onMessageShown()
        }
    }

    // Bumped whenever a dialog opens or closes, so a save that finishes late can tell whether the
    // dialog that started it is still the one on screen.
    var dialogToken by rememberSaveable { mutableIntStateOf(0) }

    fun openDialog(d: MemoryDialog) {
        onMessageShown()
        dialogToken++
        dialog = d
    }

    fun closeDialog() {
        dialogToken++
        dialog = null
        editing = false
        onMessageShown()
    }

    /** The rename dialog is one more dialog: its own token, so its save closes it even after a rotation (#141). */
    fun openRename() {
        actions.clearEditError()
        onMessageShown()
        dialogToken++
        editing = true
    }

    /**
     * Closes the dialog open right now when its save finishes; a no-op once that dialog is gone or
     * replaced. It goes through [dialogSaves] (owned by the ViewModel), so it still reaches the
     * dialog after a rotation rebuilt the page.
     */
    fun closer(): (Boolean) -> Unit {
        val started = dialogToken
        // A message still showing belongs to the last try: cleared, so this try's failure shows.
        onMessageShown()
        dialogSaves.start(started)
        return { saved -> if (saved) dialogSaves.finish(started) else dialogSaves.failed(started) }
    }

    /** Starts the open dialog's save, once: a second tap before the dialog redraws does nothing. */
    fun save(run: (onDone: (saved: Boolean) -> Unit) -> Unit) {
        if (dialogToken in dialogSaves.saving.value) return
        run(closer())
    }
    CloseOnSave(dialogSaves, dialogToken) { closeDialog() }
    // While its save runs, the open dialog waits (#139); only its own failure lets it try again.
    val savingTokens by dialogSaves.saving.collectAsState()
    val saving = dialogToken in savingTokens

    SubPageScaffold(
        modifier = modifier,
        title = page?.person?.displayName.orEmpty(),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
        actions = {
            if (page != null) {
                IconButton(onClick = { menuOpen = true }) { Icon(LatticeIcons.More, contentDescription = stringResource(Res.string.person_more)) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text(stringResource(Res.string.edit)) }, onClick = {
                        menuOpen = false
                        openRename()
                    })
                    DropdownMenuItem(
                        text = { Text(if (page.person.archived) stringResource(Res.string.person_unarchive) else stringResource(Res.string.person_archive)) },
                        onClick = {
                            menuOpen = false
                            actions.setArchived(!page.person.archived)
                        },
                    )
                    if (hasPhoto) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.photo_view)) },
                            onClick = {
                                menuOpen = false
                                onViewPhoto()
                            },
                            modifier = Modifier.testTag("menu-photo-view"),
                        )
                    }
                    if (picker != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (hasPhoto) Res.string.photo_replace else Res.string.photo_add)) },
                            onClick = {
                                menuOpen = false
                                picker.pickOne()
                            },
                            modifier = Modifier.testTag("menu-photo-pick"),
                        )
                    }
                    if (hasPhoto) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.photo_remove)) },
                            onClick = {
                                menuOpen = false
                                confirmRemovePhoto = true
                            },
                            modifier = Modifier.testTag("menu-photo-remove"),
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.menu_add_gift)) },
                        onClick = {
                            menuOpen = false
                            openDialog(MemoryDialog.AddGift)
                        },
                        modifier = Modifier.testTag("menu-add-gift"),
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.menu_add_link)) },
                        onClick = {
                            menuOpen = false
                            openDialog(MemoryDialog.AddLink)
                        },
                        modifier = Modifier.testTag("menu-add-link"),
                    )
                    if (state.stayInTouch == null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(Res.string.menu_stay_in_touch)) },
                            onClick = {
                                menuOpen = false
                                openDialog(MemoryDialog.StayInTouch)
                            },
                            modifier = Modifier.testTag("menu-stay-in-touch"),
                        )
                    }
                    DropdownMenuItem(text = { Text(stringResource(Res.string.delete)) }, onClick = {
                        menuOpen = false
                        confirmDelete = true
                    })
                }
            }
        },
    ) { padding ->
        if (page != null) {
            val items = if (tab == 0) page.withHistory else page.mentionedIn
            val hasGifts = memory != null && (memory.openGifts.isNotEmpty() || memory.giftHistory.isNotEmpty())
            // The items above the tabs: header, tiles, then each card that is shown.
            val tabsIndex = 2 + listOf(memory != null, hasGifts, state.stayInTouch != null).count { it }
            val showWith = {
                tab = 0
                scope.launch { listState.animateScrollToItem(tabsIndex) }
                Unit
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.padding(padding).fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "header") {
                    ProfileHeader(
                        page,
                        labels = relationships?.labels.orEmpty(),
                        links = relationships?.links.orEmpty(),
                        onLabels = { openDialog(MemoryDialog.Labels) },
                        onOpenPerson = onOpenPerson,
                        onEditLink = { openDialog(MemoryDialog.EditLink(it)) },
                        onUnlink = { openDialog(MemoryDialog.Unlink(it)) },
                        face = FaceActions(
                            hasPhoto = hasPhoto,
                            canPick = picker != null,
                            onPick = { picker?.pickOne() },
                            onView = onViewPhoto,
                            onRemove = { confirmRemovePhoto = true },
                        ),
                    )
                }
                item(key = "tiles") { StatTiles(page, today, moodLine, onWith = showWith) }
                if (memory != null) {
                    item(key = "about") {
                        AboutCard(
                            dates = memory.dates,
                            categories = memory.categories,
                            today = today,
                            onAddDate = { openDialog(MemoryDialog.AddDate) },
                            onAddDetail = { openDialog(MemoryDialog.AddDetail(it)) },
                            onAddGift = { openDialog(MemoryDialog.AddGift) },
                            onManageCategories = onManageCategories,
                            onEditDate = { openDialog(MemoryDialog.EditDate(it)) },
                            onEditDetail = { openDialog(MemoryDialog.EditDetail(it)) },
                            onOpenEntry = onOpenEntry,
                            modifier = cardPadding,
                        )
                    }
                    if (hasGifts) {
                        item(key = "gifts") {
                            GiftsCard(
                                open = memory.openGifts,
                                given = memory.giftHistory,
                                today = today,
                                onAdd = { openDialog(MemoryDialog.AddGift) },
                                onEdit = { openDialog(MemoryDialog.EditGift(it)) },
                                onStep = actions::setGiftStatus,
                                modifier = cardPadding,
                            )
                        }
                    }
                }
                state.stayInTouch?.let { view ->
                    item(key = "stay-in-touch") { StayInTouchCard(view, today, onEdit = { openDialog(MemoryDialog.StayInTouch) }, modifier = cardPadding) }
                }
                item(key = "tabs") {
                    SecondaryTabRow(selectedTabIndex = tab, modifier = Modifier.testTag("section-tabs")) {
                        Tab(selected = tab == 0, onClick = {
                            tab = 0
                        }, text = { Text(pluralStringResource(Res.plurals.person_tab_with, page.withHistory.size, page.withHistory.size)) })
                        Tab(selected = tab == 1, onClick = {
                            tab = 1
                        }, text = { Text(pluralStringResource(Res.plurals.person_tab_mentioned, page.mentionedIn.size, page.mentionedIn.size)) })
                    }
                }
                if (items.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            if (tab == 0) stringResource(Res.string.person_with_empty) else stringResource(Res.string.person_mentioned_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(items.take(PREVIEW), key = { "$tab-${it.id}" }) { TimelineRow(it, today, state.names) { onOpenEntry(it.id) } }
                if (items.size > PREVIEW) {
                    item(key = "see-all-$tab") {
                        val how = if (tab == 0) PersonFilter.How.WITH else PersonFilter.How.MENTIONED
                        SeeAllRow(
                            count = items.size,
                            tag = if (tab == 0) "see-all-with" else "see-all-mentioned",
                            onClick = { onSearch(SearchFilter(people = listOf(PersonFilter(page.person.id, how)))) },
                        )
                    }
                }
            }
        }
    }

    val name = page?.person?.displayName.orEmpty()
    val visibleCategories = memory?.categories?.map { it.category }.orEmpty()
    when (val d = dialog) {
        null -> Unit

        is MemoryDialog.AddDetail -> DetailDialog(
            title = stringResource(Res.string.detail_add_to, visibleCategories.firstOrNull { it.id == d.categoryId }?.name.orEmpty()),
            categories = visibleCategories,
            initialCategoryId = d.categoryId,
            initialText = "",
            error = messageText,
            saving = saving,
            onSave = { categoryId, text -> save { done -> actions.addDetail(categoryId, text, done) } },
            onDelete = null,
            onDismiss = ::closeDialog,
        )

        is MemoryDialog.EditDetail -> DetailDialog(
            title = stringResource(Res.string.detail_edit),
            categories = visibleCategories,
            initialCategoryId = d.detail.categoryId,
            initialText = d.detail.text,
            error = messageText,
            saving = saving,
            onSave = { categoryId, text -> save { done -> actions.editDetail(d.detail.id, text, categoryId, done) } },
            onDelete = {
                actions.deleteDetail(d.detail.id)
                closeDialog()
            },
            onDismiss = ::closeDialog,
            onOpenEntry = d.detail.sourceEntryId?.let { entryId ->
                {
                    closeDialog()
                    onOpenEntry(entryId)
                }
            },
        )

        MemoryDialog.AddDate -> DateDialog(
            initial = null,
            defaultMonth = today.month.ordinal + 1,
            error = messageText,
            saving = saving,
            onSave = { label, month, day, year, yearly, headsUp ->
                save { done -> actions.addDate(label, month, day, year, yearly, headsUp, done) }
            },
            onDelete = null,
            onDismiss = ::closeDialog,
        )

        is MemoryDialog.EditDate -> DateDialog(
            initial = d.date,
            defaultMonth = d.date.month,
            error = messageText,
            saving = saving,
            onSave = { label, month, day, year, yearly, headsUp ->
                save { done -> actions.editDate(d.date.id, label, month, day, year, yearly, headsUp, done) }
            },
            onDelete = {
                actions.deleteDate(d.date.id)
                closeDialog()
            },
            onDismiss = ::closeDialog,
        )

        MemoryDialog.AddGift -> GiftDialog(
            personName = name,
            initial = null,
            today = today,
            givenBefore = actions::givenBefore,
            error = messageText,
            saving = saving,
            onSave = { text, occasion, _, _, _ -> save { done -> actions.addGift(text, occasion, done) } },
            onDelete = null,
            onDismiss = ::closeDialog,
        )

        is MemoryDialog.EditGift -> GiftDialog(
            personName = name,
            initial = d.gift,
            today = today,
            givenBefore = null,
            error = messageText,
            saving = saving,
            onSave = { text, occasion, status, bought, given ->
                save { done -> actions.editGift(d.gift.id, text, occasion, status, bought, given, done) }
            },
            onDelete = {
                actions.deleteGift(d.gift.id)
                closeDialog()
            },
            onDismiss = ::closeDialog,
        )

        MemoryDialog.Labels -> LabelsDialog(
            all = state.allLabels,
            initial = relationships?.labels.orEmpty().mapTo(HashSet()) { it.id },
            error = messageText,
            saving = saving,
            onSave = { ids -> save { done -> actions.setLabels(ids, done) } },
            onManage = {
                closeDialog()
                onManageLabels()
            },
            onDismiss = ::closeDialog,
        )

        MemoryDialog.AddLink -> {
            val linked = relationships?.links.orEmpty().mapTo(HashSet()) { it.otherId }
            LinkDialog(
                personName = name,
                candidates = state.others.filter { it.id !in linked },
                editing = null,
                error = messageText,
                saving = saving,
                onSave = { otherId, otherIs, personIs -> save { done -> actions.link(otherId, otherIs, personIs, done) } },
                onDismiss = ::closeDialog,
            )
        }

        is MemoryDialog.EditLink -> LinkDialog(
            personName = name,
            candidates = emptyList(),
            editing = d.link,
            error = messageText,
            saving = saving,
            onSave = { _, otherIs, personIs -> save { done -> actions.editLink(d.link.linkId, otherIs, personIs, done) } },
            onDismiss = ::closeDialog,
        )

        is MemoryDialog.Unlink -> ConfirmDialog(
            title = stringResource(Res.string.unlink_title, d.link.otherName),
            text = stringResource(Res.string.unlink_text, name, d.link.otherName),
            onConfirm = {
                actions.unlink(d.link.linkId)
                closeDialog()
            },
            onDismiss = ::closeDialog,
            confirmText = stringResource(Res.string.unlink),
        )

        MemoryDialog.StayInTouch -> StayInTouchDialog(
            personName = name,
            current = state.stayInTouch,
            error = messageText,
            saving = saving,
            onSave = { weeks -> save { done -> actions.setStayInTouch(weeks, done) } },
            onDismiss = ::closeDialog,
        )
    }

    if (editing && page != null) {
        PersonEditDialog(
            title = stringResource(Res.string.person_edit),
            initialName = page.person.displayName,
            initialHandle = page.handles.firstOrNull()?.handle.orEmpty(),
            error = editError,
            onChange = actions::clearEditError,
            saving = saving,
            onSave = { newName, handle -> save { done -> actions.save(newName, handle, done) } },
            onDismiss = ::closeDialog,
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(Res.string.person_delete_title, name),
            text = stringResource(Res.string.person_delete_text),
            confirmText = stringResource(Res.string.delete),
            onConfirm = {
                confirmDelete = false
                actions.delete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    if (confirmRemovePhoto) {
        ConfirmDialog(
            title = stringResource(Res.string.photo_remove_title, name),
            text = stringResource(Res.string.photo_remove_text),
            confirmText = stringResource(Res.string.photo_remove_confirm),
            onConfirm = {
                confirmRemovePhoto = false
                onRemovePhoto()
            },
            onDismiss = { confirmRemovePhoto = false },
        )
    }
}

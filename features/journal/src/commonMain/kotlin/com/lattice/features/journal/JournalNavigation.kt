package com.lattice.features.journal

import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.lattice.core.data.mood.Face
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.platform.NotificationAccess
import com.lattice.features.journal.entry.read.EntryScreen
import com.lattice.features.journal.form.EntryFormScreen
import com.lattice.features.journal.form.FormStart
import com.lattice.features.journal.photos.PhotoViewerDestination
import com.lattice.features.journal.photos.PhotoViewerScreen
import com.lattice.features.journal.search.MoreFiltersScreen
import com.lattice.features.journal.search.SearchScreen
import com.lattice.features.journal.timeline.TimelineScreen
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The Journal start destination: the timeline. */
@Serializable
object TimelineDestination

private const val TEXT_MARK = "~"

/**
 * The entry form (#180): [checkIn] and [write] start a new entry, [edit] opens a saved one. Navigation has no
 * automatic type for a nullable enum, so the face travels by name; the text travels behind a marker
 * character, because a bare "null" would read back as no text at all.
 */
@Serializable
data class EntryFormDestination(
    val id: Long? = null,
    val withPerson: Long? = null,
    val writing: Boolean = false,
    val faceName: String? = null,
    val handedText: String? = null,
) {
    val start: FormStart
        get() = FormStart(
            entryId = id,
            face = faceName?.let { n -> Face.entries.firstOrNull { it.name == n } },
            withPerson = withPerson,
            text = handedText?.removePrefix(TEXT_MARK),
            writing = writing,
        )

    /** A new entry begun from a face, the shortcut or a person: everything shows. */
    val isCheckIn: Boolean get() = id == null && !writing

    /** This way in as it ended up: "Write instead" turns a check-in into writing. An edit stays one. */
    fun savedAs(writing: Boolean): EntryFormDestination = if (id == null) copy(writing = writing) else this

    companion object {
        /** With no [face], the form asks for one first; [withPerson] opens it with that person marked "with" (from Today). */
        fun checkIn(face: Face? = null, withPerson: Long? = null) = EntryFormDestination(faceName = face?.name, withPerson = withPerson)

        /** The text first, starting from [text] and [face] (the composer's ↗). */
        fun write(text: String? = null, face: Face? = null) =
            EntryFormDestination(writing = true, faceName = face?.name, handedText = text?.let { TEXT_MARK + it })

        fun edit(id: Long) = EntryFormDestination(id = id)
    }
}

/**
 * The read view of one entry. [suggest] asks it to run Find details once on open (set after a new
 * entry is saved, or by a notification).
 */
@Serializable
data class EntryDestination(val id: Long, val suggest: Boolean = false)

/**
 * The `savedStateHandle` key the form sets (true) on the read view below it after an edit is
 * saved, so that read view runs Find details once. It differs from the route's `suggest` argument
 * on purpose: an entry's `savedStateHandle` starts with the route arguments, so sharing the name
 * would make every `EntryDestination(id, suggest = true)` look like an edit was saved too.
 */
const val SUGGEST_KEY = "suggest_again"

/**
 * Leaves the form opened as [form] after it saved entry [id]: a check-in just closes, a new entry begun by
 * writing is replaced by its read view (suggest on), and an edit returns to the read view it came from and
 * flags it with [SUGGEST_KEY].
 */
fun NavController.onFormSaved(form: EntryFormDestination, id: Long) {
    when {
        form.isCheckIn -> popBackStack()

        form.id == null -> navigate(EntryDestination(id, suggest = true)) {
            popUpTo<EntryFormDestination> { inclusive = true }
        }

        else -> {
            previousBackStackEntry?.savedStateHandle?.set(SUGGEST_KEY, true)
            popBackStack()
        }
    }
}

/**
 * Leaves the form after entry [id] was deleted. If that entry's read view is
 * right under it, both go in one step, so the read view of a deleted entry never shows.
 */
fun NavController.onFormDeleted(id: Long) {
    val under = previousBackStackEntry
    val readViewOfIt = under?.destination?.hasRoute<EntryDestination>() == true && under.toRoute<EntryDestination>().id == id
    if (readViewOfIt) popBackStack<EntryDestination>(inclusive = true) else popBackStack()
}

/**
 * Opens a new check-in, unless one is already on top: then a second request (shortcut, face tap) is ignored,
 * so the form in progress is kept. Over any other form it opens on top, and that one comes back when it closes.
 */
fun NavController.navigateToCheckIn(face: Face? = null, withPerson: Long? = null) {
    val top = currentBackStackEntry
    if (top?.isEntryForm() == true && top.toRoute<EntryFormDestination>().isCheckIn) return
    navigate(EntryFormDestination.checkIn(face, withPerson))
}

/** ✎ on a read view: the entry opens in the form. */
fun NavController.openEditor(id: Long) = navigate(EntryFormDestination.edit(id))

/** The key the people picker's choice is set under on the form's entry: every id to mark "with". */
const val PICKED_PEOPLE = "picked_people"

private fun NavBackStackEntry.isEntryForm(): Boolean = destination.hasRoute<EntryFormDestination>()

/**
 * Hands the people picker's choice to the form right under it and goes back there. Only while the
 * picker is on top of one, so a second tap never reaches another screen or closes the form.
 */
fun NavController.returnPickedPeople(ids: List<Long>) {
    if (currentBackStackEntry?.isEntryForm() == true) return
    val form = previousBackStackEntry?.takeIf { it.isEntryForm() } ?: return
    form.savedStateHandle[PICKED_PEOPLE] = ids.toLongArray()
    popBackStack()
}

fun NavGraphBuilder.timelineScreen(
    onFace: (Face) -> Unit,
    onOpenEditor: (text: String, face: Face?) -> Unit,
    onOpen: (Long) -> Unit,
    onSearch: () -> Unit,
    notifications: NotificationAccess? = null,
) {
    composable<TimelineDestination> {
        TimelineScreen(onFace = onFace, onOpenEditor = onOpenEditor, onOpen = onOpen, onSearch = onSearch, notifications = notifications)
    }
}

/**
 * Journal search (#39). Its filter lives in the screen's saved state, so Back from an entry finds it as it was.
 * [filter] is a starting `SearchFilter` as JSON (Insights opens a row's "with" side, #58); the view model reads it as `filter`.
 */
@Serializable
data class SearchDestination(val filter: String? = null)

/**
 * Opens search on [filter], but only while the screen [from] is on top: a fast second tap (search is
 * on top by then) or a late one (another tab is) opens nothing.
 */
fun NavController.openSearch(filter: SearchFilter, from: KClass<out Any>) {
    if (currentBackStackEntry?.destination?.hasRoute(from) != true) return
    navigate(SearchDestination(Json.encodeToString(filter)))
}

fun NavGraphBuilder.searchScreen(onOpen: (Long) -> Unit, onMoreFilters: (SearchFilter) -> Unit, onBack: () -> Unit) {
    composable<SearchDestination> { entry ->
        val result by entry.savedStateHandle.getStateFlow<String?>(MORE_FILTERS_RESULT, null).collectAsStateWithLifecycle()
        SearchScreen(
            onOpen = onOpen,
            onMoreFilters = onMoreFilters,
            moreFiltersResult = result,
            onMoreFiltersHandled = { entry.savedStateHandle[MORE_FILTERS_RESULT] = null },
            onBack = onBack,
        )
    }
}

/** Screen B, "More filters"; [filter] is screen A's filter as JSON (the view model reads it as `filter`). */
@Serializable
data class MoreFiltersDestination(val filter: String)

/** The key screen B sets on screen A's entry when "Show N entries" is tapped: the filter as JSON. */
const val MORE_FILTERS_RESULT = "more_filters_result"

/** Opens screen B over search; ignored unless search is on top (a tap on a screen already leaving). */
fun NavController.openMoreFilters(filter: SearchFilter) {
    if (currentBackStackEntry?.destination?.hasRoute<SearchDestination>() != true) return
    navigate(MoreFiltersDestination(Json.encodeToString(filter))) { launchSingleTop = true }
}

/**
 * Hands screen B's filter to the search screen under it and goes back there. Only while screen B is
 * on top, so a second tap (or one after Back) never hands it to another screen or pops search.
 */
fun NavController.returnMoreFilters(filter: SearchFilter) {
    if (currentBackStackEntry?.destination?.hasRoute<MoreFiltersDestination>() != true) return
    previousBackStackEntry?.savedStateHandle?.set(MORE_FILTERS_RESULT, Json.encodeToString(filter))
    popBackStack()
}

fun NavGraphBuilder.moreFiltersScreen(onShow: (SearchFilter) -> Unit, onBack: () -> Unit) {
    composable<MoreFiltersDestination> {
        // Not resumedOnly: a tap during the enter transition must work. returnMoreFilters guards a second tap.
        MoreFiltersScreen(onShow = onShow, onBack = onBack)
    }
}

/**
 * The entry form. [onSaved] gets the route it was opened by and the saved entry's id (see [onFormSaved]);
 * [onDeleted] the id of an entry just deleted; [onDone] runs on a close without either. [notifications] is what
 * the save moment's reminder offer asks for access with (#125). [onPickPeople] opens the people picker with
 * those marked so far (#199); it answers through [returnPickedPeople].
 */
fun NavGraphBuilder.entryFormScreen(
    onSaved: (form: EntryFormDestination, id: Long) -> Unit,
    onDone: () -> Unit,
    onDeleted: (id: Long) -> Unit,
    onPickPeople: (marked: List<Long>) -> Unit,
    notifications: NotificationAccess? = null,
) {
    composable<EntryFormDestination> { entry ->
        val route = entry.toRoute<EntryFormDestination>()
        val picked by entry.savedStateHandle.getStateFlow<LongArray?>(PICKED_PEOPLE, null).collectAsStateWithLifecycle()
        EntryFormScreen(
            start = route.start,
            onSaved = { id, writing -> onSaved(route.savedAs(writing), id) },
            onDone = onDone,
            onDeleted = onDeleted,
            onPickPeople = onPickPeople,
            notifications = notifications,
            picked = picked?.toList(),
            onPickedHandled = { entry.savedStateHandle[PICKED_PEOPLE] = null },
        )
    }
}

/**
 * The read view; [onEdit] gets the entry's id, [onOpenPerson] opens a
 * person's page, [onOpenPhoto] the photo viewer at one of the entry's photos.
 */
fun NavGraphBuilder.entryScreen(
    onEdit: (id: Long) -> Unit,
    onOpenPerson: (Long) -> Unit,
    onOpenPhoto: (entryId: Long, index: Int) -> Unit,
    onBack: () -> Unit,
) {
    composable<EntryDestination> { entry ->
        val route = entry.toRoute<EntryDestination>()
        // Set by the editor after an edit is saved: run Find details once, then clear it.
        val suggestAgain by entry.savedStateHandle.getStateFlow(SUGGEST_KEY, false).collectAsStateWithLifecycle()
        EntryScreen(
            id = route.id,
            suggest = route.suggest,
            suggestAgain = suggestAgain,
            onSuggestAgainHandled = { entry.savedStateHandle[SUGGEST_KEY] = false },
            onEdit = { onEdit(route.id) },
            onOpenPerson = onOpenPerson,
            // A double tap on a photo must not open a second viewer: the first tap's navigation
            // takes the read view out of RESUMED at once, so the second is dropped.
            onOpenPhoto = resumedOnly(entry.lifecycle) { index: Int -> onOpenPhoto(route.id, index) },
            onBack = onBack,
        )
    }
}

/** Opens the photo viewer at photo [index] of entry [entryId]; single-top, so it never stacks on itself. */
fun NavController.openPhotoViewer(entryId: Long, index: Int) {
    navigate(PhotoViewerDestination(entryId, index)) { launchSingleTop = true }
}

/**
 * Leaves the photo viewer: pops back to just below it. Safe to call twice (its Back and its
 * "entry gone" exit can both fire): once it is off the stack this does nothing.
 */
fun NavController.leavePhotoViewer() {
    popBackStack<PhotoViewerDestination>(inclusive = true)
}

/** [block], but only while [lifecycle] is RESUMED: a tap on a screen that is already leaving is dropped. */
internal fun <T> resumedOnly(lifecycle: Lifecycle, block: (T) -> Unit): (T) -> Unit = { value ->
    if (lifecycle.currentState == Lifecycle.State.RESUMED) block(value)
}

/** The full-screen photo viewer ([PhotoViewerDestination]); [onBack] leaves it (use [leavePhotoViewer]). */
fun NavGraphBuilder.photoViewerScreen(onBack: () -> Unit) {
    composable<PhotoViewerDestination> { entry ->
        val route = entry.toRoute<PhotoViewerDestination>()
        PhotoViewerScreen(entryId = route.entryId, index = route.index, onBack = onBack)
    }
}

/**
 * Leaves screen B without its filters, only while it is on top: once it is gone (Back tapped while
 * Show leaves) or covered (a check-in opened over it), a late Back changes nothing.
 */
fun NavController.leaveMoreFilters() {
    if (currentBackStackEntry?.destination?.hasRoute<MoreFiltersDestination>() != true) return
    popBackStack()
}

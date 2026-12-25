package com.lattice.features.journal

import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import androidx.navigation.navOptions
import androidx.navigation.toRoute
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.mood.Face
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.platform.NotificationAccess
import com.lattice.features.journal.checkin.CheckInScreen
import com.lattice.features.journal.entry.EntryEditorScreen
import com.lattice.features.journal.entry.read.EntryScreen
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
 * The entry editor; [id] null writes a new entry, otherwise it edits one (a check-in is edited in the
 * check-in screen, #162: see [openEditor]). A new entry can start
 * from [text] and [face] (the timeline composer's open button); both are ignored for an existing entry.
 */
@Serializable
data class EntryEditorDestination(val id: Long? = null, val handedText: String? = null, val faceName: String? = null) {
    /**
     * Navigation has no automatic type for a nullable enum, so the face travels by name. The text travels behind
     * a marker character, because a bare "null" would read back as no text at all.
     */
    constructor(id: Long? = null, text: String? = null, face: Face?) : this(id, text?.let { TEXT_MARK + it }, face?.name)

    val text: String? get() = handedText?.removePrefix(TEXT_MARK)

    val face: Face? get() = faceName?.let { n -> Face.entries.firstOrNull { it.name == n } }
}

/**
 * The read view of one entry. [suggest] asks it to run Find details once on open (set after a new
 * entry is saved, or by a notification).
 */
@Serializable
data class EntryDestination(val id: Long, val suggest: Boolean = false)

/**
 * The `savedStateHandle` key the editor sets (true) on the read view below it after an edit is
 * saved, so that read view runs Find details once. It differs from the route's `suggest` argument
 * on purpose: an entry's `savedStateHandle` starts with the route arguments, so sharing the name
 * would make every `EntryDestination(id, suggest = true)` look like an edit was saved too.
 */
const val SUGGEST_KEY = "suggest_again"

/**
 * Routes a saved editor: a new entry replaces the editor with its read view (suggest on); an edit
 * returns to the read view it came from and flags it with [SUGGEST_KEY].
 */
fun NavController.onEditorSaved(id: Long, wasNew: Boolean) {
    if (wasNew) {
        navigate(EntryDestination(id, suggest = true)) {
            popUpTo<EntryEditorDestination> { inclusive = true }
        }
    } else {
        previousBackStackEntry?.savedStateHandle?.set(SUGGEST_KEY, true)
        popBackStack()
    }
}

/**
 * Leaves the editor, or a check-in's edit, after entry [id] was deleted. If that entry's read view is
 * right under it, both go in one step, so the read view of a deleted entry never shows.
 */
fun NavController.onEditorDeleted(id: Long) {
    val under = previousBackStackEntry
    val readViewOfIt = under?.destination?.hasRoute<EntryDestination>() == true && under.toRoute<EntryDestination>().id == id
    if (readViewOfIt) popBackStack<EntryDestination>(inclusive = true) else popBackStack()
}

/**
 * The check-in screen; [face] preselects a mood and [withPerson] opens it with that person marked "with"
 * (from Today). With [entryId] it edits that saved check-in (#162); its view model reads the id as `entryId`.
 */
@Serializable
data class CheckInDestination(val face: Face? = null, val withPerson: Long? = null, val entryId: Long? = null)

/**
 * A new check-in already on top wins: a second request (shortcut, face tap) is ignored, so the form in
 * progress is kept. An edit on top does not: the new check-in opens over it (never onto an old check-in's form).
 */
fun shouldNavigateToCheckIn(newCheckInOnTop: Boolean): Boolean = !newCheckInOnTop

/**
 * Opens a new check-in, unless one is already on top (then it does nothing). Over a check-in's edit it
 * opens on top without [navOptions]' single-top, which would reuse the edit's back-stack entry and form;
 * the edit stays underneath and comes back when the new one closes.
 */
fun NavController.navigateToCheckIn(face: Face? = null, withPerson: Long? = null, navOptions: NavOptions = checkInNavOptions()) {
    val top = currentBackStackEntry
    val checkInOnTop = top?.destination?.hasRoute<CheckInDestination>() == true
    val newCheckInOnTop = checkInOnTop && top.toRoute<CheckInDestination>().entryId == null
    if (!shouldNavigateToCheckIn(newCheckInOnTop)) return
    navigate(CheckInDestination(face, withPerson), if (checkInOnTop) navOptions { } else navOptions)
}

/** ✎ on a read view: a check-in opens in the check-in screen (#162), any other entry in the editor. */
fun NavController.openEditor(id: Long, kind: EntryKind) {
    if (kind == EntryKind.CHECKIN) navigate(CheckInDestination(entryId = id)) else navigate(EntryEditorDestination(id))
}

/** The key the people picker's choice is set under on the check-in's entry: every id to mark "with". */
const val PICKED_PEOPLE = "picked_people"

/**
 * Hands the people picker's choice to the check-in right under it and goes back there. Only while the
 * picker is on top of one, so a second tap never reaches another screen or closes the check-in.
 */
fun NavController.returnPickedPeople(ids: List<Long>) {
    if (currentBackStackEntry?.destination?.hasRoute<CheckInDestination>() == true) return
    val checkIn = previousBackStackEntry?.takeIf { it.destination.hasRoute<CheckInDestination>() } ?: return
    checkIn.savedStateHandle[PICKED_PEOPLE] = ids.toLongArray()
    popBackStack()
}

/** The default options for opening a check-in: single-top. */
fun checkInNavOptions(): NavOptions = navOptions { launchSingleTop = true }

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
 * [onSaved] gets the entry id and whether it was new; [onDeleted] the id of an entry just deleted;
 * [onDone] runs on back without saving.
 */
fun NavGraphBuilder.entryEditorScreen(
    onSaved: (id: Long, wasNew: Boolean) -> Unit,
    onDone: () -> Unit,
    onDeleted: (id: Long) -> Unit,
    notifications: NotificationAccess? = null,
) {
    composable<EntryEditorDestination> { entry ->
        val route = entry.toRoute<EntryEditorDestination>()
        val id = route.id
        EntryEditorScreen(
            id = id,
            startText = route.text,
            startFace = route.face,
            onSaved = onSaved,
            onDone = onDone,
            onDeleted = { if (id != null) onDeleted(id) else onDone() },
            notifications = notifications,
        )
    }
}

/**
 * The read view; [onEdit] gets the entry's id and kind (see [openEditor]), [onOpenPerson] opens a
 * person's page, [onOpenPhoto] the photo viewer at one of the entry's photos.
 */
fun NavGraphBuilder.entryScreen(
    onEdit: (id: Long, kind: EntryKind) -> Unit,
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
            onEdit = { kind -> onEdit(route.id, kind) },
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
 * [notifications] is what the save moment's reminder offer asks for access with (#125). An edit's save
 * calls [onEdited] and its delete [onDeleted], each with the check-in's id (#162). [onPickPeople] opens
 * the people picker with those marked so far (#199); it answers through [returnPickedPeople].
 */
fun NavGraphBuilder.checkInScreen(
    onDone: () -> Unit,
    onPickPeople: (marked: List<Long>) -> Unit,
    onEdited: (id: Long) -> Unit = { onDone() },
    onDeleted: (id: Long) -> Unit = { onDone() },
    notifications: NotificationAccess? = null,
) {
    composable<CheckInDestination> { entry ->
        val route = entry.toRoute<CheckInDestination>()
        val picked by entry.savedStateHandle.getStateFlow<LongArray?>(PICKED_PEOPLE, null).collectAsStateWithLifecycle()
        CheckInScreen(
            face = route.face,
            withPerson = route.withPerson,
            entryId = route.entryId,
            onEdited = onEdited,
            onDeleted = onDeleted,
            onDone = onDone,
            onPickPeople = onPickPeople,
            picked = picked?.toList(),
            onPickedHandled = { entry.savedStateHandle[PICKED_PEOPLE] = null },
            notifications = notifications,
        )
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

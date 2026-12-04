package com.lattice.features.journal

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import androidx.navigation.navOptions
import androidx.navigation.toRoute
import com.lattice.core.data.mood.Face
import com.lattice.features.journal.checkin.CheckInScreen
import com.lattice.features.journal.entry.EntryEditorScreen
import com.lattice.features.journal.timeline.TimelineScreen
import kotlinx.serialization.Serializable

/** The Journal start destination: the timeline. */
@Serializable
object TimelineDestination

/** The entry editor; [id] null writes a new entry, otherwise it edits (entry or check-in). */
@Serializable
data class EntryEditorDestination(val id: Long? = null)

/** The check-in screen; [face] preselects a mood. */
@Serializable
data class CheckInDestination(val face: Face? = null)

/** A check-in already on top wins: a second request (shortcut, face tap) is ignored, so the form in progress is kept. */
fun shouldNavigateToCheckIn(checkInOnTop: Boolean): Boolean = !checkInOnTop

/** Opens the check-in, unless one is already on top (then it does nothing). */
fun NavController.navigateToCheckIn(face: Face? = null, navOptions: NavOptions = checkInNavOptions()) {
    val onTop = currentBackStackEntry?.destination?.hasRoute<CheckInDestination>() == true
    if (shouldNavigateToCheckIn(onTop)) navigate(CheckInDestination(face), navOptions)
}

/** The default options for opening a check-in: single-top. */
fun checkInNavOptions(): NavOptions = navOptions { launchSingleTop = true }

fun NavGraphBuilder.timelineScreen(onFace: (Face) -> Unit, onWrite: () -> Unit, onOpen: (Long) -> Unit) {
    composable<TimelineDestination> { TimelineScreen(onFace = onFace, onWrite = onWrite, onOpen = onOpen) }
}

fun NavGraphBuilder.entryEditorScreen(onDone: () -> Unit) {
    composable<EntryEditorDestination> { entry ->
        EntryEditorScreen(id = entry.toRoute<EntryEditorDestination>().id, onDone = onDone)
    }
}

fun NavGraphBuilder.checkInScreen(onDone: () -> Unit) {
    composable<CheckInDestination> { entry ->
        CheckInScreen(face = entry.toRoute<CheckInDestination>().face, onDone = onDone)
    }
}

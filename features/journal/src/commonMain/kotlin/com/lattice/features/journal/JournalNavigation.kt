package com.lattice.features.journal

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.lattice.core.data.mood.Face
import com.lattice.features.journal.checkin.CheckInScreen
import kotlinx.serialization.Serializable

/** The Journal tab (start destination). */
@Serializable
object JournalRoute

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
fun checkInNavOptions(): NavOptions = NavOptions.Builder().setLaunchSingleTop(true).build()

fun NavGraphBuilder.journalHomeScreen(onFace: (Face) -> Unit) {
    composable<JournalRoute> { JournalHomeScreen(onFace = onFace) }
}

fun NavGraphBuilder.checkInScreen(onDone: () -> Unit) {
    composable<CheckInDestination> { entry ->
        CheckInScreen(face = entry.toRoute<CheckInDestination>().face, onDone = onDone)
    }
}

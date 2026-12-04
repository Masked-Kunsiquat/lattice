package com.lattice.features.journal

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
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

/**
 * Opens the check-in. Single-top by default: if a check-in is already on top (double tap, or the
 * shortcut firing while it is open) the open screen is reused and its form kept. A [face] that
 * arrives that way is applied to the open screen (see `CheckInScreen`).
 */
fun NavController.navigateToCheckIn(face: Face? = null, navOptions: NavOptions = checkInNavOptions()) {
    navigate(CheckInDestination(face), navOptions)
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

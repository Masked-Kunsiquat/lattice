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

fun NavController.navigateToCheckIn(face: Face? = null, navOptions: NavOptions? = null) {
    navigate(CheckInDestination(face), navOptions)
}

fun NavGraphBuilder.journalHomeScreen(onFace: (Face) -> Unit) {
    composable<JournalRoute> { JournalHomeScreen(onFace = onFace) }
}

fun NavGraphBuilder.checkInScreen(onDone: () -> Unit) {
    composable<CheckInDestination> { entry ->
        CheckInScreen(face = entry.toRoute<CheckInDestination>().face, onDone = onDone)
    }
}

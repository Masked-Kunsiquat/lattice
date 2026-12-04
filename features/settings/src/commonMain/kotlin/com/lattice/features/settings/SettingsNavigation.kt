package com.lattice.features.settings

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

/** The Settings tab. */
@Serializable
object SettingsDestination

/** The tracker board editor. */
@Serializable
object TrackerBoardDestination

/** Export and import. */
@Serializable
object DataDestination

/**
 * The Settings tab and its pages. [documents] is null where there are no file pickers (export and
 * import are then disabled). [onImportCompleted] runs after the database was replaced; the
 * platform must restart the app there (Android restarts the process).
 */
fun NavGraphBuilder.settingsGraph(
    navController: NavController,
    documents: DocumentActions?,
    onImportCompleted: () -> Unit,
) {
    composable<SettingsDestination> {
        SettingsScreen(
            onTrackerBoard = { navController.navigate(TrackerBoardDestination) },
            onData = { navController.navigate(DataDestination) },
        )
    }
    composable<TrackerBoardDestination> {
        TrackerBoardEditor(onBack = { navController.popBackStack() })
    }
    composable<DataDestination> {
        DataScreen(
            documents = documents,
            onImportCompleted = onImportCompleted,
            onBack = { navController.popBackStack() },
        )
    }
}

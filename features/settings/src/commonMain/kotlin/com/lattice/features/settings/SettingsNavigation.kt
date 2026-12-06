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

/** Reminders (digest and check-in). */
@Serializable
object RemindersDestination

/** Gemini Nano suggestions. */
@Serializable
object SuggestionsDestination

/** Export and import. */
@Serializable
object DataDestination

/**
 * The Settings tab and its pages. [documents] is null where there are no file pickers (export and
 * import are then disabled). [onImportCompleted] runs after the database was replaced; the
 * platform must restart the app there (Android restarts the process). [notifications] is null where
 * there is no permission to ask. [onCategories] and [onLabels] open the people pages (wired by App).
 */
fun NavGraphBuilder.settingsGraph(
    navController: NavController,
    documents: DocumentActions?,
    onImportCompleted: () -> Unit,
    notifications: NotificationAccess? = null,
    onCategories: () -> Unit = {},
    onLabels: () -> Unit = {},
) {
    composable<SettingsDestination> {
        SettingsScreen(
            onTrackerBoard = { navController.navigate(TrackerBoardDestination) },
            onData = { navController.navigate(DataDestination) },
            onReminders = { navController.navigate(RemindersDestination) },
            onSuggestions = { navController.navigate(SuggestionsDestination) },
            onCategories = onCategories,
            onLabels = onLabels,
        )
    }
    composable<RemindersDestination> {
        RemindersScreen(notifications = notifications, onBack = { navController.popBackStack() })
    }
    composable<SuggestionsDestination> {
        SuggestionsScreen(onBack = { navController.popBackStack() })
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

package com.lattice.features.settings

import com.lattice.core.ui.platform.NotificationAccess
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.lattice.core.data.settings.AppearanceSettings
import com.lattice.features.settings.faces.MoodFacesScreen
import com.lattice.features.settings.licences.LicenceScreen
import com.lattice.features.settings.licences.LicenceSource
import com.lattice.features.settings.licences.LicencesScreen
import com.lattice.core.data.daylio.ZipWalker
import com.lattice.features.settings.daylio.DaylioImportDestination
import com.lattice.features.settings.daylio.DaylioImportScreen
import kotlinx.serialization.Serializable
import org.koin.compose.getKoin
import org.koin.compose.viewmodel.koinViewModel
import com.lattice.features.settings.home.SettingsHomeViewModel

/** The Settings tab. */
@Serializable
object SettingsDestination

/** The tracker board editor. */
@Serializable
object TrackerBoardDestination

/** Reminders (digest and check-in). */
@Serializable
object RemindersDestination

/** The mood face style (#132). */
@Serializable
object MoodFacesDestination

/** Gemini Nano suggestions. */
@Serializable
object SuggestionsDestination

/** Export and import. */
@Serializable
object DataDestination

/** The open-source licences (#134). */
@Serializable
object LicencesDestination

/** One library's licence texts, by its id in the licence list. */
@Serializable
data class LicenceDestination(val id: String)

/**
 * The Settings tab and its pages. [documents] is null where there are no file pickers (export and
 * import are then disabled). [onImportCompleted] runs after the database was replaced; the
 * platform must restart the app there (Android restarts the process). [notifications] is null where
 * there is no permission to ask. [onLabelsAndCategories] opens the people page "Labels & categories" (wired by App).
 */
fun NavGraphBuilder.settingsGraph(
    navController: NavController,
    documents: DocumentActions?,
    onImportCompleted: () -> Unit,
    notifications: NotificationAccess? = null,
    onLabelsAndCategories: () -> Unit = {},
) {
    composable<SettingsDestination> {
        // Read again on each resume: days can pass with the settings unchanged.
        val home = koinViewModel<SettingsHomeViewModel>()
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { home.refresh() }
        // The licence list is generated into the Android build; elsewhere the row is hidden.
        val licences = getKoin().getOrNull<LicenceSource>() != null
        // The mood face choice is stored by the Android app; elsewhere the row is hidden.
        val faces = getKoin().getOrNull<AppearanceSettings>() != null
        SettingsScreen(
            viewModel = home,
            onTrackerBoard = { navController.navigate(TrackerBoardDestination) },
            onLabelsAndCategories = onLabelsAndCategories,
            onMoodFaces = if (faces) ({ navController.navigate(MoodFacesDestination) }) else null,
            onReminders = { navController.navigate(RemindersDestination) },
            onSuggestions = { navController.navigate(SuggestionsDestination) },
            onData = { navController.navigate(DataDestination) },
            onLicences = if (licences) ({ navController.navigate(LicencesDestination) }) else null,
        )
    }
    composable<RemindersDestination> {
        RemindersScreen(notifications = notifications, onBack = { navController.popBackStack() })
    }
    composable<MoodFacesDestination> {
        MoodFacesScreen(onBack = { navController.popBackStack() })
    }
    composable<SuggestionsDestination> {
        SuggestionsScreen(onBack = { navController.popBackStack() })
    }
    composable<TrackerBoardDestination> {
        TrackerBoardEditor(onBack = { navController.popBackStack() })
    }
    composable<DataDestination> {
        // The Daylio import needs a zip reader, bound on Android only.
        val daylio = getKoin().getOrNull<ZipWalker>() != null
        DataScreen(
            documents = documents,
            onImportCompleted = onImportCompleted,
            onBack = { navController.popBackStack() },
            onDaylioImport = if (daylio) ({ navController.navigate(DaylioImportDestination) }) else null,
        )
    }
    composable<LicencesDestination> {
        LicencesScreen(onOpen = { navController.navigate(LicenceDestination(it)) }, onBack = { navController.popBackStack() })
    }
    composable<LicenceDestination> { entry ->
        LicenceScreen(id = entry.toRoute<LicenceDestination>().id, onBack = { navController.popBackStack() })
    }
    composable<DaylioImportDestination> {
        DaylioImportScreen(
            documents = documents,
            onImportCompleted = onImportCompleted,
            onBack = { navController.popBackStack() },
        )
    }
}

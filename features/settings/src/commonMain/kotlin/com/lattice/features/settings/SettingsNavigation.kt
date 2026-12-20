package com.lattice.features.settings

import com.lattice.core.ui.platform.NotificationAccess
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.lattice.features.settings.licences.LicenceScreen
import com.lattice.features.settings.licences.LicenceSource
import com.lattice.features.settings.licences.LicencesScreen
import com.lattice.core.data.daylio.ZipWalker
import com.lattice.features.settings.daylio.DaylioImportDestination
import com.lattice.features.settings.daylio.DaylioImportScreen
import kotlinx.serialization.Serializable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.lattice.core.data.time.AppClock
import kotlinx.coroutines.flow.flowOf
import org.koin.compose.getKoin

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
        // Only Android binds the backup settings; elsewhere the row keeps its usual subtitle.
        val koin = getKoin()
        // Checked again on each resume: days can pass with the settings unchanged.
        val resumes = remember { MutableStateFlow(0) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes.value++ }
        val stopped by remember {
            koin.getOrNull<AutoBackupSettings>()?.let { backupStoppedFlow(it, koin.get<AppClock>(), resumes) } ?: flowOf(false)
        }.collectAsState(false)
        // The licence list is generated into the Android build; elsewhere the row is hidden.
        val licences = koin.getOrNull<LicenceSource>() != null
        SettingsScreen(
            backupsStopped = stopped,
            onLicences = if (licences) ({ navController.navigate(LicencesDestination) }) else null,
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

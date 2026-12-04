package com.lattice.shared

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.journal.EntryEditorDestination
import com.lattice.features.journal.TimelineDestination
import com.lattice.features.journal.checkInScreen
import com.lattice.features.journal.entryEditorScreen
import com.lattice.features.journal.timelineScreen
import com.lattice.features.journal.navigateToCheckIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The shared root: theme, a [Scaffold] with the bottom bar (shown on top-level tabs only) and the
 * [NavHost]. [pendingShortcut] is routed once and then [onShortcutConsumed] clears it.
 */
@Composable
fun App(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
    pendingShortcut: StateFlow<ShortcutRequest?> = MutableStateFlow(null),
    onShortcutConsumed: () -> Unit = {},
) {
    LatticeTheme {
        val request by pendingShortcut.collectAsStateWithLifecycle()
        LaunchedEffect(request) {
            val r = request ?: return@LaunchedEffect
            when (r.shortcut) {
                AppShortcut.CHECK_IN -> navController.navigateToCheckIn()
            }
            onShortcutConsumed()
        }

        val backStack by navController.currentBackStackEntryAsState()
        val onJournalTab = backStack?.destination?.hasRoute(TimelineDestination::class) == true

        Scaffold(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                // Journal is the only tab until People and Settings land.
                if (onJournalTab) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = true,
                            onClick = {},
                            icon = { Text("\uD83D\uDCD3") },
                            label = { Text("Journal") },
                        )
                    }
                }
            },
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = TimelineDestination,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            ) {
                timelineScreen(
                    onFace = { navController.navigateToCheckIn(it) },
                    onWrite = { navController.navigate(EntryEditorDestination()) },
                    onOpen = { navController.navigate(EntryEditorDestination(it)) },
                )
                entryEditorScreen(onDone = { navController.popBackStack() })
                checkInScreen(onDone = { navController.popBackStack() })
            }
        }
    }
}

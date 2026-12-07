package com.lattice.features.journal

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavOptionsTest {
    @Test fun checkInOpensSingleTop() {
        assertTrue(checkInNavOptions().shouldLaunchSingleTop())
    }

    @Test fun secondCheckInRequestIsIgnoredWhileOneIsOnTop() {
        assertFalse(shouldNavigateToCheckIn(checkInOnTop = true))
        assertTrue(shouldNavigateToCheckIn(checkInOnTop = false))
    }

    /** A bare graph with the journal's routes, driven by the same lambdas App() uses. */
    @OptIn(ExperimentalTestApi::class)
    private fun withNav(block: (NavHostController) -> Unit) = runComposeUiTest {
        lateinit var nav: NavHostController
        setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = TimelineDestination) {
                composable<TimelineDestination> {}
                composable<EntryEditorDestination> {}
                composable<EntryDestination> {}
            }
        }
        runOnIdle { block(nav) }
    }

    @Test fun newEntrySaveNavigatesToReadViewWithSuggest() = withNav { nav ->
        nav.navigate(EntryEditorDestination())
        nav.onEditorSaved(id = 5, wasNew = true)
        val top = nav.currentBackStackEntry!!
        assertTrue(top.destination.hasRoute<EntryDestination>())
        assertEquals(EntryDestination(5, suggest = true), top.toRoute<EntryDestination>())
        // The editor is gone: back from the read view returns to the timeline.
        assertFalse(nav.currentBackStack.value.any { it.destination.hasRoute<EntryEditorDestination>() })
        assertTrue(nav.previousBackStackEntry!!.destination.hasRoute<TimelineDestination>())
    }

    @Test fun editSaveReturnsToReadViewAndAsksForSuggestions() = withNav { nav ->
        nav.navigate(EntryDestination(5))
        nav.navigate(EntryEditorDestination(5))
        nav.onEditorSaved(id = 5, wasNew = false)
        val top = nav.currentBackStackEntry!!
        assertEquals(EntryDestination(5), top.toRoute<EntryDestination>())
        assertEquals(true, top.savedStateHandle.get<Boolean>(SUGGEST_KEY))
        assertFalse(nav.currentBackStack.value.any { it.destination.hasRoute<EntryEditorDestination>() })
    }

    @Test fun deletingFromTheEditorLeavesTheReadViewToo() = withNav { nav ->
        nav.navigate(EntryDestination(5))
        nav.navigate(EntryEditorDestination(5))
        nav.onEditorDeleted(5)
        assertTrue(nav.currentBackStackEntry!!.destination.hasRoute<TimelineDestination>())
        assertFalse(nav.currentBackStack.value.any { it.destination.hasRoute<EntryDestination>() })
    }

    @Test fun deletingFromAnEditorNotOverItsReadViewOnlyLeavesTheEditor() = withNav { nav ->
        nav.navigate(EntryDestination(7))
        nav.navigate(EntryEditorDestination(5))
        nav.onEditorDeleted(5)
        assertEquals(EntryDestination(7), nav.currentBackStackEntry!!.toRoute<EntryDestination>())
    }

    @Test fun editorDoneWithoutSavingLeavesNoSuggestKey() = withNav { nav ->
        nav.navigate(EntryDestination(5))
        nav.navigate(EntryEditorDestination(5))
        nav.popBackStack()
        assertFalse(nav.currentBackStackEntry!!.savedStateHandle.get<Boolean>(SUGGEST_KEY) == true)
    }

    @Test fun routeSuggestIsNotMistakenForAnEditSave() = withNav { nav ->
        // An entry's savedStateHandle starts with its route arguments, so the editor's key must
        // not be the route's `suggest`, or a new entry's route flag would also count as an edit save.
        nav.navigate(EntryDestination(5, suggest = true))
        assertFalse(nav.currentBackStackEntry!!.savedStateHandle.get<Boolean>(SUGGEST_KEY) == true)
    }
}

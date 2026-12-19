package com.lattice.features.journal

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.lattice.core.data.mood.Face
import com.lattice.core.data.search.SearchFilter
import com.lattice.features.journal.photos.PhotoViewerDestination
import kotlinx.serialization.json.Json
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
                composable<PhotoViewerDestination> {}
                composable<SearchDestination> {}
                composable<MoreFiltersDestination> {}
            }
        }
        runOnIdle { block(nav) }
    }

    @Test fun aLongHandedTextArrivesWhole() = withNav { nav ->
        val text = "a".repeat(20_000)
        nav.navigate(EntryEditorDestination(text = text, face = Face.MEH))
        val route = nav.currentBackStackEntry!!.toRoute<EntryEditorDestination>()
        assertEquals(text, route.text)
        assertEquals(Face.MEH, route.face)
    }

    @Test fun handedTextWithRouteCharactersArrivesWhole() = withNav { nav ->
        val text = "Tea & cake 100% = fun #1 / ? @mira\nsecond line \uD83D\uDE00 {braces} \"quotes\" \\ slash"
        nav.navigate(EntryEditorDestination(text = text, face = null))
        assertEquals(text, nav.currentBackStackEntry!!.toRoute<EntryEditorDestination>().text)
    }

    @Test fun theLiteralTextNullIsNotNull() = withNav { nav ->
        nav.navigate(EntryEditorDestination(text = "null", face = Face.GOOD))
        val route = nav.currentBackStackEntry!!.toRoute<EntryEditorDestination>()
        assertEquals("null", route.text)
    }

    @Test fun noHandedTextStaysNull() = withNav { nav ->
        nav.navigate(EntryEditorDestination())
        assertEquals(null, nav.currentBackStackEntry!!.toRoute<EntryEditorDestination>().text)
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

    @Test fun openingThePhotoViewerTwiceStacksOne() = withNav { nav ->
        nav.navigate(EntryDestination(5))
        nav.openPhotoViewer(5, 1)
        nav.openPhotoViewer(5, 2)
        assertEquals(1, nav.currentBackStack.value.count { it.destination.hasRoute<PhotoViewerDestination>() })
    }

    @Test fun leavingThePhotoViewerTwicePopsOnlyIt() = withNav { nav ->
        nav.navigate(EntryDestination(5))
        nav.openPhotoViewer(5, 0)
        // The viewer's own Back and its "entry gone" exit can both fire.
        nav.leavePhotoViewer()
        nav.leavePhotoViewer()
        assertEquals(EntryDestination(5), nav.currentBackStackEntry!!.toRoute<EntryDestination>())
    }

    @Test fun aTapCountsOnlyWhileTheReadViewIsResumed() {
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        owner.registry.currentState = Lifecycle.State.RESUMED
        val opened = mutableListOf<Int>()
        val tap = resumedOnly(owner.lifecycle) { i: Int -> opened += i; owner.registry.currentState = Lifecycle.State.STARTED }
        tap(1)
        // The first tap navigated away (the read view is no longer resumed): a quick second tap is dropped.
        tap(2)
        assertEquals(listOf(1), opened)
    }

    private fun NavHostController.onTop(): String = currentBackStackEntry!!.destination.route.orEmpty()

    /** A fast double tap on an Insights row opens search once, with its filter. */
    @Test fun openSearchTwiceOpensItOnce() = withNav { nav ->
        val f = SearchFilter(text = "walk")
        nav.openSearch(f, from = TimelineDestination::class)
        nav.openSearch(f, from = TimelineDestination::class)
        assertEquals(1, nav.currentBackStack.value.count { it.destination.hasRoute<SearchDestination>() })
        assertEquals(f, Json.decodeFromString<SearchFilter>(nav.currentBackStackEntry!!.toRoute<SearchDestination>().filter!!))
    }

    /** A late tap (another tab already on top) opens nothing over that tab. */
    @Test fun openSearchOnlyFromItsScreen() = withNav { nav ->
        nav.navigate(EntryEditorDestination())
        nav.openSearch(SearchFilter(text = "walk"), from = TimelineDestination::class)
        assertTrue(nav.currentBackStackEntry!!.destination.hasRoute<EntryEditorDestination>(), nav.onTop())
    }

    @Test fun oddCharactersSurviveTheMoreFiltersRoute() = withNav { nav ->
        val f = SearchFilter(text = "\"the dog\" 100% a/b?c#d&e=1 + ~x 😀 é", places = setOf("café/bar?"))
        nav.navigate(SearchDestination())
        nav.openMoreFilters(f)
        val route = nav.currentBackStackEntry!!.toRoute<MoreFiltersDestination>()
        assertEquals(f, Json.decodeFromString<SearchFilter>(route.filter))
    }

    @Test fun showTwiceHandsBackOnceAndLeavesSearchOpen() = withNav { nav ->
        val f = SearchFilter(places = setOf("cafe"))
        nav.navigate(SearchDestination())
        nav.openMoreFilters(SearchFilter())
        nav.returnMoreFilters(f)
        nav.currentBackStackEntry!!.savedStateHandle.remove<String>(MORE_FILTERS_RESULT)
        nav.returnMoreFilters(f)
        assertTrue(nav.currentBackStackEntry!!.destination.hasRoute<SearchDestination>(), nav.onTop())
        assertEquals(null, nav.currentBackStackEntry!!.savedStateHandle.get<String>(MORE_FILTERS_RESULT), "a second Show is ignored")
    }

    @Test fun backRightAfterShowLeavesSearchOpen() = withNav { nav ->
        nav.navigate(SearchDestination())
        nav.openMoreFilters(SearchFilter())
        nav.returnMoreFilters(SearchFilter(places = setOf("cafe")))
        nav.leaveMoreFilters()
        assertTrue(nav.currentBackStackEntry!!.destination.hasRoute<SearchDestination>(), nav.onTop())
        assertTrue(nav.currentBackStackEntry!!.savedStateHandle.get<String>(MORE_FILTERS_RESULT) != null, "the filter handed back is kept")
    }

    @Test fun backFromALeavingMoreFiltersNeverClosesWhatOpenedOverIt() = withNav { nav ->
        nav.navigate(SearchDestination())
        nav.openMoreFilters(SearchFilter())
        // Something opens over More filters (the "Check in" shortcut, say), then a late Back reaches More filters.
        nav.navigate(EntryDestination(5))
        nav.leaveMoreFilters()
        assertTrue(nav.currentBackStackEntry!!.destination.hasRoute<EntryDestination>(), nav.onTop())
    }

    @Test fun moreFiltersOpensOnlyFromSearch() = withNav { nav ->
        nav.navigate(SearchDestination())
        nav.navigate(EntryDestination(5))
        nav.openMoreFilters(SearchFilter())
        assertTrue(nav.currentBackStackEntry!!.destination.hasRoute<EntryDestination>(), nav.onTop())
    }
}


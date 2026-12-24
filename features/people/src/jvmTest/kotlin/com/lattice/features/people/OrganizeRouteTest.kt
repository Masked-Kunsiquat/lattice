package com.lattice.features.people

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlin.test.Test
import kotlin.test.assertEquals

/** The one route of "Labels & categories" (#170) carries the tab it opens on. */
@OptIn(ExperimentalTestApi::class)
class OrganizeRouteTest {
    @Test fun theRouteCarriesItsTab() = runComposeUiTest {
        lateinit var nav: NavHostController
        setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = PeopleDestination) {
                composable<PeopleDestination> {}
                composable<LabelsAndCategoriesDestination> {}
            }
        }
        runOnIdle { nav.navigate(LabelsAndCategoriesDestination(PeopleOrganizeTab.CATEGORIES)) }
        runOnIdle { assertEquals(PeopleOrganizeTab.CATEGORIES, nav.currentBackStackEntry!!.toRoute<LabelsAndCategoriesDestination>().tab) }
        runOnIdle { nav.navigate(LabelsAndCategoriesDestination()) }
        runOnIdle { assertEquals(PeopleOrganizeTab.LABELS, nav.currentBackStackEntry!!.toRoute<LabelsAndCategoriesDestination>().tab) }
    }
}

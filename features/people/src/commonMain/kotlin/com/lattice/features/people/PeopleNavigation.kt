package com.lattice.features.people

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.lattice.core.data.search.SearchFilter
import com.lattice.features.people.today.TodayScreen
import kotlinx.serialization.Serializable

/** The People tab. */
@Serializable
object PeopleDestination

/** One person's page. */
@Serializable
data class PersonDestination(val id: Long)

/** Manage the detail categories (add, rename, hide, reorder, delete). */
@Serializable
object CategoriesDestination

/** Manage the relationship labels (add, rename, delete). */
@Serializable
object LabelsDestination

/** Today's reminders (dates and stay in touch) with snoozes. */
@Serializable
object TodayDestination

/**
 * [onOpenEntry] opens the entry read view, [onSearch] opens search on a filter (from the person
 * page) and [onCheckIn] opens a check-in with that person marked "with" (from Today); they are passed in so this module does not depend on the journal.
 */
fun NavGraphBuilder.peopleGraph(
    onOpenEntry: (Long) -> Unit,
    onSearch: (SearchFilter) -> Unit,
    onCheckIn: (personId: Long) -> Unit,
    navController: NavController,
) {
    composable<PeopleDestination> {
        PeopleListScreen(
            onOpenPerson = { navController.navigate(PersonDestination(it)) },
            onOpenToday = { navController.navigate(TodayDestination) },
        )
    }
    composable<PersonDestination> { entry ->
        PersonScreen(
            id = entry.toRoute<PersonDestination>().id,
            onOpenEntry = onOpenEntry,
            onOpenPerson = { navController.navigate(PersonDestination(it)) },
            onBack = { navController.popBackStack() },
            onManageLabels = { navController.navigate(LabelsDestination) },
            onManageCategories = { navController.navigate(CategoriesDestination) },
            onSearch = onSearch,
        )
    }
    composable<TodayDestination> {
        TodayScreen(
            onOpenPerson = { navController.navigate(PersonDestination(it)) },
            onCheckIn = onCheckIn,
            onBack = { navController.popBackStack() },
        )
    }
    composable<CategoriesDestination> { CategoriesScreen(onBack = { navController.popBackStack() }) }
    composable<LabelsDestination> { LabelsScreen(onBack = { navController.popBackStack() }) }
}

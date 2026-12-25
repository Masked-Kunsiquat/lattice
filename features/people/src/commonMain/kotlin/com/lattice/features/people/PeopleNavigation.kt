package com.lattice.features.people

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.lattice.core.data.search.SearchFilter
import com.lattice.features.people.photo.PersonPhotoDestination
import com.lattice.features.people.photo.PersonPhotoScreen
import com.lattice.features.people.today.TodayScreen
import kotlinx.serialization.Serializable

/** The People tab. */
@Serializable
object PeopleDestination

/** One person's page. */
@Serializable
data class PersonDestination(val id: Long)

/**
 * "Labels & categories" (#170): manage the relationship labels and the detail categories, opening
 * on [tab]. The tab travels by name: navigation has no enum type off Android.
 */
@Serializable
data class LabelsAndCategoriesDestination(val tabName: String = PeopleOrganizeTab.LABELS.name) {
    constructor(tab: PeopleOrganizeTab) : this(tab.name)

    val tab: PeopleOrganizeTab get() = PeopleOrganizeTab.entries.firstOrNull { it.name == tabName } ?: PeopleOrganizeTab.LABELS
}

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
            onManageLabels = { navController.navigate(LabelsAndCategoriesDestination(PeopleOrganizeTab.LABELS)) },
            onManageCategories = { navController.navigate(LabelsAndCategoriesDestination(PeopleOrganizeTab.CATEGORIES)) },
            onSearch = onSearch,
            onViewPhoto = { navController.navigate(PersonPhotoDestination(entry.toRoute<PersonDestination>().id)) { launchSingleTop = true } },
        )
    }
    composable<PersonPhotoDestination> { entry ->
        PersonPhotoScreen(personId = entry.toRoute<PersonPhotoDestination>().personId, onBack = { navController.popBackStack() })
    }
    composable<TodayDestination> {
        TodayScreen(
            onOpenPerson = { navController.navigate(PersonDestination(it)) },
            onCheckIn = onCheckIn,
            onBack = { navController.popBackStack() },
        )
    }
    composable<LabelsAndCategoriesDestination> { entry ->
        LabelsAndCategoriesScreen(initialTab = entry.toRoute<LabelsAndCategoriesDestination>().tab, onBack = { navController.popBackStack() })
    }
}

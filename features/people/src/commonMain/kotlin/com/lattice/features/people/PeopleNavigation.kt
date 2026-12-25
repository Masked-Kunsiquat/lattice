package com.lattice.features.people

import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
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
 * The check-in's people picker (#199), opening with [selected] ticked. The ids travel as text: they
 * are only read back here.
 */
@Serializable
data class PeoplePickerDestination(val selected: String = "") {
    constructor(ids: Collection<Long>) : this(ids.joinToString(","))

    val ids: Set<Long> get() = selected.split(",").mapNotNull { it.toLongOrNull() }.toSet()
}

/** Opens the picker with [selected] ticked; single-top, so a double tap opens one. */
fun NavController.openPeoplePicker(selected: Collection<Long>) {
    navigate(PeoplePickerDestination(selected)) { launchSingleTop = true }
}

/** Leaves the picker without its choice, only while it is on top (a second tap changes nothing). */
private fun NavController.leavePeoplePicker() {
    if (currentBackStackEntry?.destination?.hasRoute<PeoplePickerDestination>() == true) popBackStack()
}

/**
 * [onOpenEntry] opens the entry read view, [onSearch] opens search on a filter (from the person
 * page), [onCheckIn] opens a check-in with that person marked "with" (from Today) and [onPicked]
 * takes the picker's choice back to the check-in under it; they are passed in so this module does not depend on the journal.
 */
fun NavGraphBuilder.peopleGraph(
    onOpenEntry: (Long) -> Unit,
    onSearch: (SearchFilter) -> Unit,
    onCheckIn: (personId: Long) -> Unit,
    onPicked: (List<Long>) -> Unit,
    navController: NavController,
) {
    composable<PeopleDestination> {
        PeopleListScreen(
            onOpenPerson = { navController.navigate(PersonDestination(it)) },
            onOpenToday = { navController.navigate(TodayDestination) },
        )
    }
    composable<PeoplePickerDestination> { entry ->
        PeoplePickerScreen(
            initial = entry.toRoute<PeoplePickerDestination>().ids,
            onDone = onPicked,
            onBack = { navController.leavePeoplePicker() },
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

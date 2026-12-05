package com.lattice.features.people

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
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

/** [onOpenEntry] opens the entry editor; it is passed in so this module does not depend on the journal. */
fun NavGraphBuilder.peopleGraph(onOpenEntry: (Long) -> Unit, navController: NavController) {
    composable<PeopleDestination> {
        PeopleListScreen(onOpenPerson = { navController.navigate(PersonDestination(it)) })
    }
    composable<PersonDestination> { entry ->
        PersonScreen(
            id = entry.toRoute<PersonDestination>().id,
            onOpenEntry = onOpenEntry,
            onOpenPerson = { navController.navigate(PersonDestination(it)) },
            onBack = { navController.popBackStack() },
            onManageLabels = { navController.navigate(LabelsDestination) },
            onManageCategories = { navController.navigate(CategoriesDestination) },
        )
    }
    composable<CategoriesDestination> { CategoriesScreen(onBack = { navController.popBackStack() }) }
    composable<LabelsDestination> { LabelsScreen(onBack = { navController.popBackStack() }) }
}

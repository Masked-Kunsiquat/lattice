package com.lattice.features.people

import androidx.compose.runtime.Composable
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.theme.LatticeTheme

/** Labels actions that do nothing, for a test about the categories tab or the screen itself. */
internal object NoLabels : LabelsActions {
    override fun add(name: String, onDone: () -> Unit) = Unit
    override fun rename(id: Long, name: String, onDone: () -> Unit) = Unit
    override fun delete(id: Long) = Unit
}

/** Categories actions that do nothing. */
internal object NoCategories : CategoriesActions {
    override fun add(name: String, onDone: () -> Unit) = Unit
    override fun rename(id: Long, name: String, onDone: () -> Unit) = Unit
    override fun setHidden(id: Long, hidden: Boolean) = Unit
    override fun move(id: Long, toIndex: Int, onFailed: () -> Unit) = Unit
    override fun delete(id: Long) = Unit
    override suspend fun detailCount(id: Long): DataResult<Int> = DataResult.Success(0)
}

/** The "Labels & categories" screen as the route shows it, with both tabs' contents (#170). */
@Composable
internal fun OrganizeHost(
    initialTab: PeopleOrganizeTab,
    labels: List<RelationshipLabel> = emptyList(),
    labelActions: LabelsActions = NoLabels,
    labelMessage: UiText? = null,
    categories: List<DetailCategory> = emptyList(),
    categoryActions: CategoriesActions = NoCategories,
    categoryMessage: UiText? = null,
) {
    LatticeTheme {
        LabelsAndCategoriesContent(
            initialTab = initialTab,
            onBack = {},
            labels = { snackbar -> LabelsContent(labels, labelActions, labelMessage, {}, snackbar) },
            categories = { snackbar -> CategoriesContent(categories, categoryActions, categoryMessage, {}, snackbar) },
        )
    }
}

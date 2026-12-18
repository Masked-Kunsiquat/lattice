package com.lattice.features.people

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.search.SearchFilter
import com.lattice.features.people.page.PersonContent
import org.koin.compose.viewmodel.koinViewModel

/**
 * A person's page: wires [PersonViewModel] to the stateless [PersonContent]. Leaves through
 * [onBack] when the person is deleted. Re-reads today on every resume, so "in N days" is right
 * after midnight.
 */
@Composable
fun PersonScreen(
    id: Long,
    onOpenEntry: (Long) -> Unit,
    onOpenPerson: (Long) -> Unit,
    onBack: () -> Unit,
    onManageLabels: () -> Unit,
    onManageCategories: () -> Unit,
    onSearch: (SearchFilter) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PersonViewModel = koinViewModel(key = "person-$id"),
) {
    LaunchedEffect(id) { viewModel.open(id) }
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshDay()
        onPauseOrDispose { }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val editError by viewModel.editError.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val today by viewModel.today.collectAsStateWithLifecycle()
    val moodLine by viewModel.moodLine.collectAsStateWithLifecycle()
    LaunchedEffect(state.loaded, state.page == null) { if (state.loaded && state.page == null) onBack() }

    PersonContent(
        state = state,
        actions = viewModel,
        today = today,
        editError = editError,
        message = message,
        onMessageShown = viewModel::clearMessage,
        onOpenEntry = onOpenEntry,
        onOpenPerson = onOpenPerson,
        onBack = onBack,
        modifier = modifier,
        onManageLabels = onManageLabels,
        onManageCategories = onManageCategories,
        dialogSaves = viewModel.dialogSaves,
        moodLine = moodLine,
        onSearch = onSearch,
    )
}

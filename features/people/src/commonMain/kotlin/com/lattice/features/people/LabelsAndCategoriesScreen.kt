package com.lattice.features.people

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.categories_title
import com.lattice.features.people.resources.labels_title
import com.lattice.features.people.resources.organize_title
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/** The tabs of [LabelsAndCategoriesScreen], in their order on screen. */
enum class PeopleOrganizeTab { LABELS, CATEGORIES }

@Composable
fun LabelsAndCategoriesScreen(
    initialTab: PeopleOrganizeTab,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    labelsViewModel: LabelsViewModel = koinViewModel(),
    categoriesViewModel: CategoriesViewModel = koinViewModel(),
) {
    val labels by labelsViewModel.labels.collectAsStateWithLifecycle()
    val labelsMessage by labelsViewModel.message.collectAsStateWithLifecycle()
    val categories by categoriesViewModel.categories.collectAsStateWithLifecycle()
    val categoriesMessage by categoriesViewModel.message.collectAsStateWithLifecycle()
    LabelsAndCategoriesContent(
        initialTab = initialTab,
        onBack = onBack,
        modifier = modifier,
        labels = { snackbar ->
            LabelsContent(labels, labelsViewModel, labelsMessage, labelsViewModel::clearMessage, snackbar, dialogSaves = labelsViewModel.dialogSaves)
        },
        categories = { snackbar ->
            CategoriesContent(
                categories,
                categoriesViewModel,
                categoriesMessage,
                categoriesViewModel::clearMessage,
                snackbar,
                dialogSaves = categoriesViewModel.dialogSaves,
            )
        },
    )
}

/**
 * "Labels & categories" (#170): how people are organized, as two tabs over a pager (a tap or a
 * swipe switches). [initialTab] only starts it; the open tab survives rotation and process death.
 * Each tab shows its messages in the screen's one snackbar host.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelsAndCategoriesContent(
    initialTab: PeopleOrganizeTab,
    onBack: () -> Unit,
    labels: @Composable (SnackbarHostState) -> Unit,
    categories: @Composable (SnackbarHostState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbar = remember { SnackbarHostState() }
    val pager = rememberPagerState(initialPage = initialTab.ordinal) { PeopleOrganizeTab.entries.size }
    val scope = rememberCoroutineScope()
    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.organize_title),
        onBack = onBack,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = pager.currentPage) {
                for (tab in PeopleOrganizeTab.entries) {
                    Tab(
                        selected = pager.currentPage == tab.ordinal,
                        onClick = { scope.launch { pager.animateScrollToPage(tab.ordinal) } },
                        text = { Text(stringResource(if (tab == PeopleOrganizeTab.LABELS) Res.string.labels_title else Res.string.categories_title)) },
                        modifier = Modifier.testTag("organize-tab-${tab.name.lowercase()}"),
                    )
                }
            }
            // Both tabs stay composed (there are only two), so a message from the tab not on screen
            // still reaches the snackbar, and switching tabs never cuts one off (CodeRabbit, #182).
            HorizontalPager(pager, Modifier.weight(1f).testTag("organize-pager"), beyondViewportPageCount = 1, key = { it }) { page ->
                when (PeopleOrganizeTab.entries[page]) {
                    PeopleOrganizeTab.LABELS -> labels(snackbar)
                    PeopleOrganizeTab.CATEGORIES -> categories(snackbar)
                }
            }
        }
    }
}

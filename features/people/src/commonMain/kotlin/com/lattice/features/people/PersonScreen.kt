package com.lattice.features.people

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.photos.LocalPhotoPicker
import com.lattice.core.ui.photos.ReceivePickedPhotos
import com.lattice.features.people.page.PersonContent
import com.lattice.features.people.photo.CropScreen
import com.lattice.features.people.photo.PersonPhotoViewModel
import com.lattice.features.people.photo.Stage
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
    onViewPhoto: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PersonViewModel = koinViewModel(key = "person-$id"),
    photoViewModel: PersonPhotoViewModel = koinViewModel(key = "person-photo-$id"),
) {
    LaunchedEffect(id) {
        viewModel.open(id)
        photoViewModel.open(id)
    }
    // A photo picked while Android recreated the activity is held and handed over here (#128).
    ReceivePickedPhotos(LocalPhotoPicker.current, photoViewModel::onPicked)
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

    // Keeps the page's tab, place and open dialog while the crop is shown instead of it.
    val page = rememberSaveableStateHolder()
    val photo by photoViewModel.state.collectAsStateWithLifecycle()
    if (photo.stage != Stage.None) {
        // The crop takes the page's place while a photo is read and cropped.
        CropScreen(
            name = state.page?.person?.displayName.orEmpty(),
            stage = photo.stage,
            message = photo.message,
            onSave = photoViewModel::save,
            onCancel = photoViewModel::cancel,
            modifier = modifier,
        )
        return
    }

    page.SaveableStateProvider("page") {
        PersonContent(
            state = state,
            actions = viewModel,
            today = today,
            editError = editError,
            message = photo.message ?: message,
            onMessageShown = {
                photoViewModel.messageShown()
                viewModel.clearMessage()
            },
            onViewPhoto = onViewPhoto,
            onRemovePhoto = photoViewModel::remove,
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
}

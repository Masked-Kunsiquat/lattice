package com.lattice.features.people.photo

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.ui.components.PinnedSaveBar
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.photos.CropPhoto
import com.lattice.core.ui.photos.rememberCropState
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.photo_reading
import com.lattice.features.people.resources.photo_save
import com.lattice.features.people.resources.photo_title
import org.jetbrains.compose.resources.stringResource

/**
 * The page's crop step (#128), shown in place of the page while [stage] is [Stage.Reading] or
 * [Stage.Cropping]: the photo under a round window and a pinned Save. Back, and the system Back,
 * leave without saving ([onCancel]) except while a save runs. [message] is a failed save, on the
 * save bar. Saving at once keeps the photo as it first appeared (the middle).
 */
@Composable
fun CropScreen(
    name: String,
    stage: Stage,
    message: UiText?,
    onSave: (SquareCrop) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val saving = (stage as? Stage.Cropping)?.saving == true
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = true,
        onBackCompleted = { if (!saving) onCancel() },
    )
    val cropping = stage as? Stage.Cropping
    val state = cropping?.let { rememberCropState(it.preview.width, it.preview.height) }
    SubPageScaffold(
        modifier = modifier,
        title = stringResource(Res.string.photo_title, name),
        onBack = onCancel,
        backEnabled = !saving,
        bottomBar = {
            if (cropping != null && state != null) {
                PinnedSaveBar(
                    saveText = stringResource(Res.string.photo_save),
                    enabled = !saving,
                    onSave = { onSave(state.crop) },
                    error = message?.text(),
                    saveModifier = Modifier.testTag("photo-save"),
                )
            }
        },
    ) { padding ->
        if (cropping != null && state != null) {
            CropPhoto(cropping.preview, state, Modifier.padding(padding).fillMaxSize().testTag("crop-photo"), enabled = !saving)
        } else {
            val reading = stringResource(Res.string.photo_reading)
            Box(Modifier.padding(padding).fillMaxSize().semantics { contentDescription = reading }, contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

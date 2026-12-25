package com.lattice.features.people.photo

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.ui.components.SubPageScaffold
import com.lattice.core.ui.photos.PhotoImage
import com.lattice.core.ui.photos.ZoomablePhoto
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.photo_large
import kotlinx.coroutines.flow.catch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** A person's photo, large (#128). */
@Serializable
data class PersonPhotoDestination(val personId: Long)

/** What the large view knows of the photo: [loaded] once the photos were read, [photo] null when the person has none. */
internal class PhotoLookup(val loaded: Boolean, val photo: PhotoRef?)

/** The large view of [personId]'s photo; it leaves by itself when the photo goes (removed, or the person deleted). */
@Composable
fun PersonPhotoScreen(
    personId: Long,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    photos: PersonPhotoRepository = koinInject(),
) {
    val lookup by produceState(PhotoLookup(loaded = false, photo = null), photos, personId) {
        photos.photos.catch { emit(emptyMap()) }.collect { value = PhotoLookup(loaded = true, photo = it[personId]) }
    }
    PersonPhotoContent(lookup.photo, lookup.loaded, onBack, modifier)
}

/**
 * The photo zoomable on black, as the entry photo viewer is. Nothing closes it before the photos
 * were read ([loaded]): a restored page would otherwise close at once. [image] draws the photo (a
 * seam for tests).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PersonPhotoContent(
    photo: PhotoRef?,
    loaded: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    image: @Composable (PhotoRef, String?, Modifier) -> Unit = { p, description, m ->
        PhotoImage(p, PhotoVariant.FULL, description, m, contentScale = ContentScale.Fit)
    },
) {
    val gone = loaded && photo == null
    LaunchedEffect(gone) { if (gone) onBack() }
    SubPageScaffold(
        modifier = modifier,
        title = {},
        onBack = onBack,
        backColor = Color.White,
        containerColor = Color.Black,
        barColors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black),
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize().testTag("person-photo")) {
            if (photo != null) {
                ZoomablePhoto(photo, stringResource(Res.string.photo_large), onZoomed = {}, image = image)
            }
        }
    }
}

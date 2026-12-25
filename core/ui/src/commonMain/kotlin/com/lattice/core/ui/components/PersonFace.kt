package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.ui.photos.PhotoImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import org.koin.compose.koinInject

/** Every person's photo by id, provided by `App()`; empty until read, and if it can't be read. */
val LocalPersonPhotos = compositionLocalOf<Map<Long, PhotoRef>> { emptyMap() }

/**
 * Reads every person's photo once for the whole app and provides it as [LocalPersonPhotos]. A read
 * that fails shows no error, a photo is never worth one: the faces stay as they were (initials, if
 * none were read yet) and it is tried again ([retrying]).
 */
@Composable
fun ProvidePersonPhotos(
    photos: PersonPhotoRepository = koinInject(),
    content: @Composable () -> Unit,
) {
    val map by remember(photos) { photos.photos.retrying() }.collectAsState(emptyMap())
    CompositionLocalProvider(LocalPersonPhotos provides map, content = content)
}

/** Collects again after a failure, waiting [firstMs] and then twice as long each time, up to 64 times that. */
internal fun <T> Flow<T>.retrying(firstMs: Long = 1_000): Flow<T> = retryWhen { _, attempt ->
    delay(firstMs shl attempt.coerceAtMost(6L).toInt())
    true
}

/** The largest face drawn from the 256 px thumbnail; a larger one uses the stored photo. */
private val THUMBNAIL_FACE_MAX = 64.dp

/**
 * The person's photo in a circle, or their initials (no photo, still loading, or a photo that
 * can't be opened: never an error text inside a small face). Decorative, as [InitialsFace] is: the
 * name beside it says who it is. A screen that makes the face a control describes it on a parent.
 */
@Composable
fun PersonFace(
    name: String,
    personId: Long,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    imageLoader: ImageLoader? = null,
) {
    val photo = LocalPersonPhotos.current[personId]
    if (photo == null) {
        InitialsFace(name, seed = personId, modifier = modifier, size = size)
    } else {
        Box(modifier.size(size).clip(CircleShape).clearAndSetSemantics { hideFromAccessibility() }) {
            PhotoImage(
                photo = photo,
                variant = if (size <= THUMBNAIL_FACE_MAX) PhotoVariant.THUMB else PhotoVariant.FULL,
                contentDescription = null,
                modifier = Modifier.size(size),
                imageLoader = imageLoader ?: koinInject(),
                fallback = { InitialsFace(name, seed = personId, size = size) },
            )
        }
    }
}

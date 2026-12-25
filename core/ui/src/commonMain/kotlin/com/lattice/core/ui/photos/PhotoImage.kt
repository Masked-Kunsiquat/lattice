package com.lattice.core.ui.photos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import coil3.ImageLoader
import kotlinx.coroutines.delay
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoVariant
import org.koin.compose.koinInject
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.photo_unavailable
import org.jetbrains.compose.resources.stringResource

/** How many times a failed photo is loaded again before it stays failed. */
internal const val PHOTO_RETRIES = 3

/** Shown, and announced, in place of a photo that cannot be read or decoded. */
/**
 * A stored photo, decrypted in memory. Shows "This photo can't be opened" when it cannot be read or decoded.
 *
 * [contentDescription] is announced in both states (with that text after it when the photo
 * failed). Pass null only under a parent that describes its photos itself (the timeline's "N photos"
 * row): the photo then exposes nothing to accessibility, the error text included.
 *
 * A failed load is tried again [PHOTO_RETRIES] times, 1, 2 and then 4 s apart (a read can fail for a
 * moment, a Keystore error); errors are never cached, so each try reads the file again.
 *
 * With a [fallback] (#128: a person's initials) it is drawn instead of the error text, and under
 * the photo until it has loaded, so a small face never holds words. Without one, nothing changes.
 */
@Composable
fun PhotoImage(
    photo: PhotoRef,
    variant: PhotoVariant,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    imageLoader: ImageLoader = koinInject(),
    fallback: (@Composable () -> Unit)? = null,
) {
    val source = remember(photo.fileName, variant) { PhotoSource(photo.fileName, variant) }
    var failed by remember(source) { mutableStateOf(false) }
    var retries by remember(source) { mutableIntStateOf(0) }
    LaunchedEffect(failed) {
        if (failed && retries < PHOTO_RETRIES) {
            delay(1_000L shl retries)
            retries++
            failed = false
        }
    }
    if (fallback != null) {
        var loaded by remember(source) { mutableStateOf(false) }
        Box(modifier, contentAlignment = Alignment.Center) {
            if (!loaded) fallback()
            if (!failed) {
                AsyncImage(
                    model = source,
                    contentDescription = contentDescription,
                    imageLoader = imageLoader,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = contentScale,
                    onState = {
                        if (it is AsyncImagePainter.State.Error) failed = true
                        if (it is AsyncImagePainter.State.Success) loaded = true
                    },
                )
            }
        }
    } else if (failed) {
        val unavailable = stringResource(Res.string.photo_unavailable)
        val label = contentDescription?.let { "$it. $unavailable" }
        Box(
            modifier.clearAndSetSemantics { if (label != null) this.contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                unavailable,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    } else {
        AsyncImage(
            model = source,
            contentDescription = contentDescription,
            imageLoader = imageLoader,
            modifier = modifier,
            contentScale = contentScale,
            onState = { if (it is AsyncImagePainter.State.Error) failed = true },
        )
    }
}

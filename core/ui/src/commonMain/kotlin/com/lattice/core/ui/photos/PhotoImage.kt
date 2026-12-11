package com.lattice.core.ui.photos

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoVariant
import org.koin.compose.koinInject

/**
 * A stored photo, decrypted in memory. Shows "This photo can't be opened" when it cannot be read or
 * decoded. A null [contentDescription] leaves it to the parent (a row that describes its photos at once).
 */
@Composable
fun PhotoImage(
    photo: PhotoRef,
    variant: PhotoVariant,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    imageLoader: ImageLoader = koinInject(),
) {
    val source = remember(photo.fileName, variant) { PhotoSource(photo.fileName, variant) }
    var failed by remember(source) { mutableStateOf(false) }
    if (failed) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                "This photo can't be opened",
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

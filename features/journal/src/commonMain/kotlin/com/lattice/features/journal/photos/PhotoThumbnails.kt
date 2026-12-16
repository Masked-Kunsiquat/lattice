package com.lattice.features.journal.photos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.ui.photos.PhotoImage
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.photo_count
import com.lattice.features.journal.resources.photo_open
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.journal.resources.photo_n_of

/** Draws one photo with its content description (null: none of its own); a seam so tests need neither Koin nor Coil. */
internal typealias PhotoSlot = @Composable (photo: PhotoRef, contentDescription: String?, modifier: Modifier) -> Unit

/** The content description of photo [index] (0-based) of [count]. */
@Composable
internal fun photoLabel(index: Int, count: Int): String = pluralStringResource(Res.plurals.photo_n_of, count, index + 1, count)

/** The default [PhotoSlot] for thumbnails: the stored 256 px thumbnail, cropped square. */
internal val ThumbnailSlot: PhotoSlot = { photo, description, modifier ->
    PhotoImage(photo, PhotoVariant.THUMB, description, modifier)
}

/** How many thumbnails the timeline shows before "+N". */
internal const val TIMELINE_PHOTOS = 3

/** "+N" after the timeline's thumbnails, for an entry with [count] photos. */
internal fun morePhotosLabel(count: Int): String = "+${count - TIMELINE_PHOTOS}"

/** What the timeline row says about its photos: "1 photo", "N photos". */
@Composable
internal fun photoCountLabel(count: Int): String = pluralStringResource(Res.plurals.photo_count, count, count)

private val TimelineThumb = 64.dp

/**
 * The timeline's photos: up to three small square thumbnails, then "+N" for the rest. The row is
 * part of the entry's one clickable item, so TalkBack hears a single "N photos", not each
 * thumbnail and the "+N".
 */
@Composable
internal fun TimelinePhotos(photos: List<PhotoRef>, photo: PhotoSlot = ThumbnailSlot) {
    if (photos.isEmpty()) return
    val countLabel = photoCountLabel(photos.size)
    Row(
        modifier = Modifier.semantics { contentDescription = countLabel },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        photos.take(TIMELINE_PHOTOS).forEachIndexed { i, p ->
            photo(p, null, Modifier.size(TimelineThumb).clip(RoundedCornerShape(8.dp)).testTag("timeline-photo-$i"))
        }
        if (photos.size > TIMELINE_PHOTOS) {
            Text(
                morePhotosLabel(photos.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics { testTag = "timeline-photo-more" },
            )
        }
    }
}

/** The read view's photos: every one, three to a row; tapping one calls [onOpen] with its index. */
@Composable
internal fun PhotoGrid(photos: List<PhotoRef>, onOpen: (index: Int) -> Unit, photo: PhotoSlot = ThumbnailSlot) {
    if (photos.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        photos.chunked(3).forEachIndexed { row, chunk ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                chunk.forEachIndexed { col, p ->
                    val i = row * 3 + col
                    val openLabel = stringResource(Res.string.photo_open)
                    photo(
                        p,
                        photoLabel(i, photos.size),
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(4.dp))
                            .testTag("entry-photo-$i")
                            .clickable(onClickLabel = openLabel) { onOpen(i) },
                    )
                }
                repeat(3 - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

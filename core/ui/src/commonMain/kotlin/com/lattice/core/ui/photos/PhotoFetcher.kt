package com.lattice.core.ui.photos

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.PhotoVariant
import kotlinx.coroutines.withContext
import okio.Buffer

/** What Coil loads: one stored photo file, by name and variant. */
data class PhotoSource(val fileName: String, val variant: PhotoVariant)

/** Thrown into Coil's error path when the store has no readable bytes for a [PhotoSource]. */
class PhotoUnavailableException : RuntimeException("Photo unavailable")

/** Reads and decrypts through [PhotoStore] in memory; the bytes never touch the disk. */
internal class PhotoFetcher(
    private val store: PhotoStore,
    private val source: PhotoSource,
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bytes = withContext(photoIoDispatcher) { store.read(source.fileName, source.variant) }
            ?: throw PhotoUnavailableException()
        return SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), photoFileSystem),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    class Factory(private val store: PhotoStore) : Fetcher.Factory<PhotoSource> {
        override fun create(data: PhotoSource, options: Options, imageLoader: ImageLoader): Fetcher =
            PhotoFetcher(store, data)
    }
}

/** Memory-cache key `"<fileName>:<variant>"`. */
internal object PhotoKeyer : Keyer<PhotoSource> {
    override fun key(data: PhotoSource, options: Options): String = "${data.fileName}:${data.variant}"
}

/** The one loader for photos: memory cache only (no disk cache, so no decrypted bytes on disk), no network. */
fun createPhotoImageLoader(context: PlatformContext, store: PhotoStore): ImageLoader =
    ImageLoader.Builder(context)
        .components {
            add(PhotoKeyer)
            add(PhotoFetcher.Factory(store))
        }
        .diskCache(null)
        .build()

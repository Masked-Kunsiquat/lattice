package com.lattice.core.ui.photos

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.PhotoVariant
import kotlinx.coroutines.withContext
import okio.Buffer

/** What Coil loads: one stored photo file, by name and variant. */
internal data class PhotoSource(val fileName: String, val variant: PhotoVariant)

/** Thrown into Coil's error path when the store has no readable bytes for a [PhotoSource]. */
internal class PhotoUnavailableException : RuntimeException("Photo unavailable")

/**
 * Reads and decrypts through [PhotoStore] in memory; the plain bytes never touch the disk. The
 * result is an `okio.Buffer`-backed [ImageSource] (never `ImageSource(file = ...)`, which would
 * need a plain file), so no decoder can ask for a file path. The data source is
 * [DataSource.MEMORY]: Coil must not treat it as a disk read it could cache or re-read.
 */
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
            dataSource = DataSource.MEMORY,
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

/** The share of the app's memory the decoded-photo cache may use. */
internal const val PHOTO_MEMORY_CACHE_PERCENT = 0.15

/**
 * The one loader for photos. Nothing decrypted reaches the disk:
 * - no disk cache (`diskCache(null)`), only a memory cache bounded to [PHOTO_MEMORY_CACHE_PERCENT]
 *   of the app's memory;
 * - photos come only through [PhotoFetcher] (in-memory buffers);
 * - the only decoders are Coil's built-in bitmap ones: no gif, svg or video modules (they could
 *   spill frames to files), and no network module.
 */
fun createPhotoImageLoader(context: PlatformContext, store: PhotoStore): ImageLoader =
    ImageLoader.Builder(context)
        .components {
            add(PhotoKeyer)
            add(PhotoFetcher.Factory(store))
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, PHOTO_MEMORY_CACHE_PERCENT).build() }
        .diskCache(null)
        .build()

package com.lattice.core.ui.photos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import coil3.EventListener
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.ui.theme.LatticeTheme
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

@OptIn(ExperimentalTestApi::class)
class PhotoImageTest {
    private fun png(): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(8, 6, BufferedImage.TYPE_INT_RGB), "png", out)
        return out.toByteArray()
    }

    @Test fun missingPhotoShowsPlaceholderAndKeepsItsLabel() = runComposeUiTest {
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, InMemoryPhotoStore())
        setContent {
            LatticeTheme {
                PhotoImage(PhotoRef("gone", 10, 10), PhotoVariant.THUMB, "Photo 1 of 2", imageLoader = loader)
            }
        }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithContentDescription("Photo 1 of 2. This photo can't be opened").fetchSemanticsNodes().isNotEmpty()
        }
        // What accessibility reads (the merged tree): the error text is not announced on its own.
        onNodeWithText("This photo can't be opened").assertDoesNotExist()
    }

    @Test fun aFailedPhotoWithoutALabelAnnouncesNothing() = runComposeUiTest {
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, InMemoryPhotoStore())
        setContent {
            LatticeTheme {
                Column {
                    // The labelled one shows when the failure has been drawn.
                    PhotoImage(PhotoRef("gone", 10, 10), PhotoVariant.THUMB, "Photo", imageLoader = loader)
                    Box(Modifier.semantics(mergeDescendants = true) { contentDescription = "2 photos" }) {
                        PhotoImage(PhotoRef("gone", 10, 10), PhotoVariant.THUMB, null, imageLoader = loader)
                    }
                }
            }
        }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithContentDescription("Photo. This photo can't be opened").fetchSemanticsNodes().isNotEmpty()
        }
        waitForIdle()
        // What accessibility reads (the merged tree): the error text is not announced on its own.
        onNodeWithText("This photo can't be opened").assertDoesNotExist()
        onNodeWithContentDescription("2 photos").assert(hasText("This photo can't be opened").not())
    }

    @Test fun loaderHasNoDiskCache() {
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, InMemoryPhotoStore())
        assertNull(loader.diskCache)
    }

    @Test fun storedPhotoLoadsThroughTheStore() = runBlocking<Unit> {
        val store = InMemoryPhotoStore()
        val name = (store.add(png()) as com.lattice.core.data.util.DataResult.Success).data.fileName
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, store)
        val result = loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(PhotoSource(name, PhotoVariant.FULL)).build())
        assertIs<SuccessResult>(result)
        // Decrypted in memory: never reported as read from disk.
        assertEquals(DataSource.MEMORY, result.dataSource)
        val missing = loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(PhotoSource("nope", PhotoVariant.FULL)).build())
        assertIs<ErrorResult>(missing)
        assertIs<PhotoUnavailableException>(missing.throwable)
    }

    @Test fun memoryCacheIsBounded() {
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, InMemoryPhotoStore())
        val cache = assertNotNull(loader.memoryCache)
        assertTrue(cache.maxSize > 0)
        assertTrue(cache.maxSize <= (Runtime.getRuntime().maxMemory() * PHOTO_MEMORY_CACHE_PERCENT).toLong() + 1, "max ${cache.maxSize}")
    }

    @Test fun memoryCacheKeyIsNameAndVariant() {
        val key = PhotoKeyer.key(PhotoSource("abc", PhotoVariant.THUMB), coil3.request.Options(PlatformContext.INSTANCE))
        assertEquals("abc:THUMB", key)
    }

    /** Reads fail until [healthy]: a Keystore that comes back. */
    private class FlakyReads(private val inner: InMemoryPhotoStore) : PhotoStore by inner {
        @Volatile var healthy = false
        override suspend fun read(fileName: String, variant: PhotoVariant): ByteArray? =
            if (healthy) inner.read(fileName, variant) else null
    }

    @Test fun aPhotoThatFailsForAMomentLoadsOnARetry() = runComposeUiTest {
        val inner = InMemoryPhotoStore()
        val name = runBlocking { (inner.add(png()) as com.lattice.core.data.util.DataResult.Success).data.fileName }
        val store = FlakyReads(inner)
        val successes = java.util.concurrent.atomic.AtomicInteger()
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, store).newBuilder()
            .eventListener(object : EventListener() {
                override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                    successes.incrementAndGet()
                }
            })
            .build()
        setContent {
            LatticeTheme { PhotoImage(PhotoRef(name, 8, 6), PhotoVariant.THUMB, "Photo", imageLoader = loader) }
        }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithContentDescription("Photo. This photo can't be opened").fetchSemanticsNodes().isNotEmpty()
        }
        store.healthy = true
        mainClock.advanceTimeBy(1_100)
        // The retry itself succeeds (the label alone shows while it is still loading).
        waitUntil(timeoutMillis = 5_000) { successes.get() == 1 }
        // And it is announced by its own label again, without the error.
        onNodeWithContentDescription("Photo").assertExists()
    }
}

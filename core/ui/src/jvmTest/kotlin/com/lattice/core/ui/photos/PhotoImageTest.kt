package com.lattice.core.ui.photos

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import coil3.PlatformContext
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.ui.theme.LatticeTheme
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import coil3.decode.DataSource

@OptIn(ExperimentalTestApi::class)
class PhotoImageTest {
    private fun png(): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(8, 6, BufferedImage.TYPE_INT_RGB), "png", out)
        return out.toByteArray()
    }

    @Test fun missingPhotoShowsPlaceholder() = runComposeUiTest {
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, InMemoryPhotoStore())
        setContent {
            LatticeTheme {
                PhotoImage(PhotoRef("gone", 10, 10), PhotoVariant.THUMB, "A photo", imageLoader = loader)
            }
        }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("This photo can't be opened").fetchSemanticsNodes().isNotEmpty()
        }
        onNodeWithText("This photo can't be opened").assertExists()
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
}

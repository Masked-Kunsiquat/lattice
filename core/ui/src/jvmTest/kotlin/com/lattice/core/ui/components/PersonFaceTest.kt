package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import coil3.EventListener
import coil3.PlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.photos.createPhotoImageLoader
import com.lattice.core.ui.theme.LatticeTheme
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalTestApi::class)
class PersonFaceTest {
    private fun png(): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", out)
        return out.toByteArray()
    }

    private fun stored(store: InMemoryPhotoStore): PhotoRef =
        runBlocking { (store.add(png()) as DataResult.Success).data }.let { PhotoRef(it.fileName, it.width, it.height) }

    private val anyDescription = SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription)

    /** The photos are read again after a failure, so a photo saved later still shows. */
    @Test fun aFailedReadIsTriedAgain() = runBlocking {
        var reads = 0
        val source = flow {
            if (++reads <= 2) throw IOException("busy")
            emit("photos")
        }
        assertEquals("photos", withTimeout(5_000) { source.retrying(firstMs = 1).first() })
        assertEquals(3, reads)
    }

    @Test fun withoutAPhotoItIsTheInitials() = runComposeUiTest {
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, InMemoryPhotoStore())
        setContent { LatticeTheme { PersonFace("Sam Lee", personId = 7, imageLoader = loader) } }
        onNodeWithText("SL", useUnmergedTree = true).assertExists()
    }

    @Test fun withAPhotoItIsThePhoto() = runComposeUiTest {
        val store = InMemoryPhotoStore()
        val photo = stored(store)
        val successes = AtomicInteger()
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, store).newBuilder()
            .eventListener(object : EventListener() {
                override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                    successes.incrementAndGet()
                }
            })
            .build()
        setContent {
            LatticeTheme {
                CompositionLocalProvider(LocalPersonPhotos provides mapOf(7L to photo)) {
                    PersonFace("Sam Lee", personId = 7, imageLoader = loader)
                }
            }
        }
        // The photo itself is loaded, and the initials are only there until it has.
        waitUntil(timeoutMillis = 5_000) { successes.get() >= 1 }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("SL", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun aPhotoThatFailsIsTheInitials() = runComposeUiTest {
        // The file is gone: the loader fails. Never an error text inside the face.
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, InMemoryPhotoStore())
        setContent {
            LatticeTheme {
                CompositionLocalProvider(LocalPersonPhotos provides mapOf(7L to PhotoRef("gone", 8, 8))) {
                    PersonFace("Sam Lee", personId = 7, imageLoader = loader)
                }
            }
        }
        waitForIdle()
        Thread.sleep(500)
        waitForIdle()
        onNodeWithText("SL", useUnmergedTree = true).assertExists()
        onAllNodesWithText("This photo can't be opened", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun itSaysNothingToAScreenReader() = runComposeUiTest {
        val store = InMemoryPhotoStore()
        val photo = stored(store)
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, store)
        var withPhoto by mutableStateOf(false)
        setContent {
            LatticeTheme {
                CompositionLocalProvider(LocalPersonPhotos provides if (withPhoto) mapOf(7L to photo) else emptyMap()) {
                    Box(Modifier) { PersonFace("Sam Lee", personId = 7, imageLoader = loader) }
                }
            }
        }
        // The merged tree is what accessibility reads.
        onAllNodesWithText("SL").assertCountEquals(0)
        onAllNodes(anyDescription).assertCountEquals(0)
        withPhoto = true
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("SL", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        onAllNodes(anyDescription).assertCountEquals(0)
    }

    @Test fun removingThePhotoBringsTheInitialsBack() = runComposeUiTest {
        val store = InMemoryPhotoStore()
        val photo = stored(store)
        val loader = createPhotoImageLoader(PlatformContext.INSTANCE, store)
        var photos by mutableStateOf(mapOf(7L to photo))
        setContent {
            LatticeTheme { CompositionLocalProvider(LocalPersonPhotos provides photos) { PersonFace("Sam Lee", personId = 7, imageLoader = loader) } }
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("SL", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        photos = emptyMap()
        waitForIdle()
        onNodeWithText("SL", useUnmergedTree = true).assertExists()
    }
}

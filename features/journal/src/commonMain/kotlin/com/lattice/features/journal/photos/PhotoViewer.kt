package com.lattice.features.journal.photos

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.ui.photos.PhotoImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel

/** The full-screen viewer of entry [entryId]'s photos, opened at photo [index] (0-based). */
@Serializable
data class PhotoViewerDestination(val entryId: Long, val index: Int)

/** [loaded] once the entry was read; [photos] is empty when the entry is gone or has none. */
data class PhotoViewerUiState(val loaded: Boolean = false, val photos: List<PhotoRef> = emptyList())

class PhotoViewerViewModel(private val journal: JournalRepository) : ViewModel() {
    private val _state = MutableStateFlow(PhotoViewerUiState())
    val state: StateFlow<PhotoViewerUiState> = _state.asStateFlow()
    private var started = false

    /** Follows entry [id]'s photos. Only the first call counts. */
    fun open(id: Long) {
        if (started) return
        started = true
        viewModelScope.launch {
            journal.item(id).collect { item -> _state.value = PhotoViewerUiState(loaded = true, photos = item?.photos.orEmpty()) }
        }
    }
}

/** The viewer screen; leaves via [onBack] when the entry is gone or has no photos left. */
@Composable
fun PhotoViewerScreen(
    entryId: Long,
    index: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PhotoViewerViewModel = koinViewModel(),
) {
    LaunchedEffect(entryId) { viewModel.open(entryId) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gone = state.loaded && state.photos.isEmpty()
    LaunchedEffect(gone) { if (gone) onBack() }
    if (state.photos.isEmpty()) {
        Box(modifier.fillMaxSize().background(Color.Black))
    } else {
        PhotoViewerContent(state.photos, index, onBack, modifier)
    }
}

private const val MAX_ZOOM = 5f

/**
 * The entry's photos full screen, one per page: swipe between them, pinch to zoom (pan while
 * zoomed), Back to leave. There is deliberately no share action. [image] draws one photo (a seam
 * for tests).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhotoViewerContent(
    photos: List<PhotoRef>,
    initialIndex: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    image: PhotoSlot = { photo, description, m -> PhotoImage(photo, PhotoVariant.FULL, description, m, contentScale = ContentScale.Fit) },
) {
    val pager = rememberPagerState(initialPage = initialIndex.coerceIn(0, (photos.size - 1).coerceAtLeast(0))) { photos.size }
    // The page whose photo is zoomed, if any. Swiping is off while it is the current page, so a pan
    // moves the photo; a page that leaves composition (or zooms out) clears it, so swiping never stays off.
    var zoomedPage by remember { mutableStateOf<Int?>(null) }
    Scaffold(
        modifier = modifier,
        containerColor = Color.Black,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    TextButton(onClick = onBack, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text("Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black),
                windowInsets = WindowInsets(0),
            )
        },
    ) { padding ->
        HorizontalPager(
            state = pager,
            userScrollEnabled = zoomedPage == null || zoomedPage != pager.currentPage,
            key = { photos[it].fileName },
            modifier = Modifier.padding(padding).fillMaxSize().testTag("photo-viewer-pager"),
        ) { page ->
            ZoomablePhoto(
                photo = photos[page],
                description = photoLabel(page, photos.size),
                onZoomed = { isZoomed ->
                    if (isZoomed) zoomedPage = page else if (zoomedPage == page) zoomedPage = null
                },
                image = image,
            )
        }
    }
}

@Composable
private fun ZoomablePhoto(photo: PhotoRef, description: String, onZoomed: (Boolean) -> Unit, image: PhotoSlot) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val transform = rememberTransformableState { _, zoomChange, panChange, _ ->
        // Zooms about the page centre (the centroid is not used).
        scale = (scale * zoomChange).coerceIn(1f, MAX_ZOOM)
        // Pan no further than the zoomed photo overflows the page on each side.
        val max = panLimit(size, photo.width, photo.height, scale)
        val next = offset + panChange
        offset = Offset(next.x.coerceIn(-max.x, max.x), next.y.coerceIn(-max.y, max.y))
    }
    val isZoomed = scale > 1f
    val currentOnZoomed by rememberUpdatedState(onZoomed)
    LaunchedEffect(isZoomed) { currentOnZoomed(isZoomed) }
    DisposableEffect(Unit) { onDispose { currentOnZoomed(false) } }
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { size = it }
            // A one-finger drag pans only while zoomed; otherwise it goes to the pager.
            .transformable(transform, canPan = { scale > 1f }),
    ) {
        image(
            photo,
            description,
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        )
    }
}

/**
 * How far a photo shown with `ContentScale.Fit` on a [page] can pan each way at [scale]: half of
 * what the zoomed, fitted photo overflows the page by, and 0 on an axis it does not overflow (it
 * stays centred). An unknown photo size counts as filling the page.
 */
internal fun panLimit(page: IntSize, photoWidth: Int, photoHeight: Int, scale: Float): Offset {
    if (page.width <= 0 || page.height <= 0) return Offset.Zero
    val (fittedW, fittedH) = if (photoWidth <= 0 || photoHeight <= 0) {
        page.width.toFloat() to page.height.toFloat()
    } else {
        val fit = minOf(page.width.toFloat() / photoWidth, page.height.toFloat() / photoHeight)
        photoWidth * fit to photoHeight * fit
    }
    return Offset(
        ((fittedW * scale - page.width) / 2f).coerceAtLeast(0f),
        ((fittedH * scale - page.height) / 2f).coerceAtLeast(0f),
    )
}

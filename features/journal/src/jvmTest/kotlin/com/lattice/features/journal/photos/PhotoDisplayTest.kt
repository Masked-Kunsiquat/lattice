package com.lattice.features.journal.photos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.journal.entry.read.EntryContent
import com.lattice.features.journal.entry.read.EntryUiState
import com.lattice.features.journal.timeline.DaySection
import com.lattice.features.journal.timeline.TimelineContent
import com.lattice.features.journal.timeline.TimelineUiState
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class PhotoDisplayTest {
    private val day = LocalDate(2026, 12, 4)

    private fun photos(n: Int) = List(n) { PhotoRef("p$it", 10, 10) }

    private fun item(photos: List<PhotoRef>) = TimelineItem(
        id = 42,
        kind = EntryKind.ENTRY,
        occurredAt = Instant.parse("2026-12-04T09:05:00Z"),
        localDate = day,
        mood = null,
        text = "A walk by the river.",
        trackers = emptyList(),
        withPeople = emptyList(),
        mentioned = emptyList(),
        photos = photos,
    )

    /** Stands in for PhotoImage (no Koin, no Coil): a box carrying the description, if any. */
    private val fake: @Composable (PhotoRef, String?, Modifier) -> Unit = { _, description, m ->
        Box(m.size(40.dp).then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier))
    }

    @Composable
    private fun Timeline(photos: List<PhotoRef>) {
        LatticeTheme {
            TimelineContent(
                state = TimelineUiState(days = listOf(DaySection(day, null, listOf(item(photos)))), loaded = true),
                today = day,
                onFace = {},
                onWrite = {},
                onOpen = {},
                onSearch = {},
                photo = fake,
            )
        }
    }

    @Composable
    private fun Read(photos: List<PhotoRef>, onOpenPhoto: (Int) -> Unit) {
        LatticeTheme {
            EntryContent(
                state = EntryUiState(loaded = true, entry = item(photos), sentences = listOf("A walk by the river."), zone = TimeZone.UTC),
                onBack = {},
                onEdit = {},
                onOpenPerson = {},
                onSaveTo = { _, _, _, _, done -> done(false) },
                onFindDetails = {},
                onMessageShown = {},
                onOpenPhoto = onOpenPhoto,
                photo = fake,
            )
        }
    }

    // The timeline row is one clickable (merged) node, so its thumbnails are found in the unmerged tree.
    @Test fun timelineShowsThreeAndACount() = runComposeUiTest {
        setContent { Timeline(photos(5)) }
        (0..2).forEach { onNodeWithTag("timeline-photo-$it", useUnmergedTree = true).assertExists() }
        onNodeWithTag("timeline-photo-3", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag("timeline-photo-more", useUnmergedTree = true).assertExists()
        assertEquals("+2", morePhotosLabel(5))
    }

    // TalkBack reads the merged row: one "N photos", never each thumbnail or the "+N".
    @Test fun timelineReadsOnePhotoCount() = runComposeUiTest {
        setContent { Timeline(photos(5)) }
        onNodeWithContentDescription("5 photos").assertExists()
        onNodeWithContentDescription("Photo", substring = true).assertDoesNotExist()
        onNodeWithContentDescription("Photo", substring = true, useUnmergedTree = true).assertDoesNotExist()
        onNodeWithText("+2").assertDoesNotExist()
    }

    @Test fun timelineSaysOnePhoto() = runComposeUiTest {
        setContent { Timeline(photos(1)) }
        onNodeWithContentDescription("1 photo").assertExists()
    }

    @Test fun timelineShowsNoCountForThree() = runComposeUiTest {
        setContent { Timeline(photos(3)) }
        (0..2).forEach { onNodeWithTag("timeline-photo-$it", useUnmergedTree = true).assertExists() }
        onNodeWithTag("timeline-photo-3", useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag("timeline-photo-more", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun readViewShowsAllPhotos() = runComposeUiTest {
        setContent { Read(photos(5)) {} }
        (0..4).forEach { onNodeWithTag("entry-photo-$it").assertExists() }
        onNodeWithTag("entry-photo-5").assertDoesNotExist()
        onNodeWithContentDescription("Photo 5 of 5").assertExists()
    }

    @Test fun tappingAPhotoOpensTheViewerAtIt() = runComposeUiTest {
        val all = photos(5)
        var opened by mutableStateOf<Int?>(null)
        setContent {
            // Stands in for the NavHost: a tap navigates to PhotoViewerDestination(entryId, index).
            val index = opened
            if (index == null) {
                Read(all) { opened = it }
            } else {
                val route = PhotoViewerDestination(entryId = 42, index = index)
                LatticeTheme { PhotoViewerContent(all, route.index, onBack = {}, image = fake) }
            }
        }
        onNodeWithTag("entry-photo-3").performScrollTo().performClick()
        waitForIdle()
        assertEquals(3, opened)
        onNodeWithContentDescription("Photo 4 of 5").assertIsDisplayed()
    }

    @Test fun viewerSwipesBetweenPhotos() = runComposeUiTest {
        setContent { LatticeTheme { PhotoViewerContent(photos(5), initialIndex = 1, onBack = {}, image = fake) } }
        onNodeWithContentDescription("Photo 2 of 5").assertIsDisplayed()
        onNodeWithTag("photo-viewer-pager").performTouchInput { swipeLeft() }
        waitForIdle()
        onNodeWithContentDescription("Photo 3 of 5").assertIsDisplayed()
    }

    @Test fun aZoomedPhotoBlocksSwipingUntilItLeaves() = runComposeUiTest {
        var shown by mutableStateOf(photos(5))
        setContent { LatticeTheme { PhotoViewerContent(shown, initialIndex = 1, onBack = {}, image = fake) } }
        onNodeWithTag("photo-viewer-pager").performTouchInput {
            pinch(center - Offset(20f, 0f), center - Offset(150f, 0f), center + Offset(20f, 0f), center + Offset(150f, 0f))
        }
        waitForIdle()
        onNodeWithTag("photo-viewer-pager").performTouchInput { swipeLeft() }
        waitForIdle()
        // Zoomed: the drag pans the photo instead of changing page.
        onNodeWithContentDescription("Photo 2 of 5").assertIsDisplayed()

        // The zoomed photo goes away (its page leaves composition): swiping works again.
        shown = shown.filterNot { it.fileName == "p1" }
        waitForIdle()
        onNodeWithTag("photo-viewer-pager").performTouchInput { swipeLeft() }
        waitForIdle()
        onNodeWithContentDescription("Photo 3 of 4").assertIsDisplayed()
    }

    @Test fun viewerHasNoShareAction() = runComposeUiTest {
        setContent { LatticeTheme { PhotoViewerContent(photos(2), initialIndex = 0, onBack = {}, image = fake) } }
        onNodeWithContentDescription("Photo 1 of 2").assertIsDisplayed()
        onNodeWithContentDescription("Back").assertExists()
        onAllNodes(hasText("Share", substring = true, ignoreCase = true)).assertCountEquals(0)
        onAllNodes(hasContentDescription("Share", substring = true, ignoreCase = true)).assertCountEquals(0)
    }

    @Test fun panningStopsAtTheFittedPhotosEdges() {
        val page = androidx.compose.ui.unit.IntSize(1080, 1800)
        // A wide photo fits as 1080 x 270: at 5x it overflows across, but 1350 px is still shorter than the page.
        assertEquals(Offset((1080f * 5 - 1080) / 2, 0f), panLimit(page, 2048, 512, 5f))
        // Zoomed far enough, it overflows vertically too, only by the photo's own height.
        assertEquals(Offset((1080f * 8 - 1080) / 2, (270f * 8 - 1800) / 2), panLimit(page, 2048, 512, 8f))
        assertEquals(Offset.Zero, panLimit(page, 2048, 512, 1f))
        // Unknown size: the page itself.
        assertEquals(Offset(540f, 900f), panLimit(page, 0, 0, 2f))
    }
}

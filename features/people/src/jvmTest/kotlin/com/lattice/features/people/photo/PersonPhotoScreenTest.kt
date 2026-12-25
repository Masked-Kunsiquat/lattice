package com.lattice.features.people.photo

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PersonPhotoScreenTest {
    private val photo = PhotoRef("sam-photo", 64, 64)

    @Test fun theLargeViewShowsThePhotoAndBackLeaves() = runComposeUiTest {
        var backs = 0
        setContent {
            LatticeTheme {
                PersonPhotoContent(photo, loaded = true, onBack = { backs++ }, image = { _, d, m -> Box(m.testTag("the-photo")) })
            }
        }
        onNodeWithTag("the-photo").assertExists()
        assertEquals(0, backs)
        onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    @Test fun theLargeViewClosesWhenThePhotoGoes() = runComposeUiTest {
        var backs = 0
        var current by mutableStateOf<PhotoRef?>(photo)
        setContent {
            LatticeTheme {
                PersonPhotoContent(current, loaded = true, onBack = { backs++ }, image = { _, _, m -> Box(m.testTag("the-photo")) })
            }
        }
        waitForIdle()
        assertEquals(0, backs)
        current = null
        waitForIdle()
        assertEquals(1, backs)
    }

    @Test fun theLargeViewStaysUntilThePhotosAreRead() = runComposeUiTest {
        var backs = 0
        setContent {
            LatticeTheme { PersonPhotoContent(null, loaded = false, onBack = { backs++ }, image = { _, _, m -> Box(m) }) }
        }
        waitForIdle()
        assertEquals(0, backs)
    }
}

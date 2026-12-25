package com.lattice.features.people.page

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.ui.photos.PhotoPicker
import com.lattice.core.ui.photos.PickedPhotoInbox
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PersonPhotoActionsTest {
    private val photo = PhotoRef("sam-photo", 64, 64)

    private class Picks {
        var one = 0
        var many = 0
        val picker = PhotoPicker(launch = { many++ }, launchOne = { one++ }, results = PickedPhotoInbox())
    }

    private fun ComposeUiTest.show(
        withPhoto: Boolean,
        picks: Picks? = Picks(),
        events: MutableList<String> = mutableListOf(),
    ) = showPerson(
        state(),
        photo = mutableStateOf(if (withPhoto) photo else null),
        picker = picks?.picker,
        photoEvents = events,
    )

    private fun ComposeUiTest.face() = onNodeWithTag("person-face")

    private fun ComposeUiTest.menu() {
        onNodeWithContentDescription("More").performClick()
    }

    @Test fun aTapWithoutAPhotoPicks() = runComposeUiTest {
        val picks = Picks()
        show(withPhoto = false, picks)
        face().performClick()
        assertEquals(1, picks.one)
        assertEquals(0, picks.many)
    }

    @Test fun aTapWithAPhotoOpensIt() = runComposeUiTest {
        val picks = Picks()
        val events = mutableListOf<String>()
        show(withPhoto = true, picks, events)
        face().performClick()
        assertEquals(listOf("view"), events)
        assertEquals(0, picks.one)
    }

    @Test fun holdingOffersViewReplaceAndRemove() = runComposeUiTest {
        val picks = Picks()
        val events = mutableListOf<String>()
        show(withPhoto = true, picks, events)
        face().performTouchInput { longClick() }
        // Holding only opens the options; nothing is chosen yet.
        assertEquals(emptyList(), events)
        assertEquals(0, picks.one)
        onNodeWithTag("face-view").assertExists()
        onNodeWithTag("face-replace").assertExists()
        onNodeWithTag("face-remove").assertExists()
    }

    @Test fun holdingThenViewOpensThePhoto() = runComposeUiTest {
        val events = mutableListOf<String>()
        show(withPhoto = true, Picks(), events)
        face().performTouchInput { longClick() }
        onNodeWithTag("face-view").performClick()
        assertEquals(listOf("view"), events)
    }

    @Test fun holdingThenReplacePicks() = runComposeUiTest {
        val picks = Picks()
        show(withPhoto = true, picks)
        face().performTouchInput { longClick() }
        onNodeWithTag("face-replace").performClick()
        assertEquals(1, picks.one)
    }

    @Test fun holdingThenRemoveAsksFirst() = runComposeUiTest {
        val events = mutableListOf<String>()
        show(withPhoto = true, Picks(), events)
        face().performTouchInput { longClick() }
        onNodeWithTag("face-remove").performClick()
        onNodeWithText("Remove Sam's photo?").assertExists()
        assertEquals(emptyList(), events)
    }

    @Test fun holdingWithoutAPhotoPicks() = runComposeUiTest {
        val picks = Picks()
        show(withPhoto = false, picks)
        face().performTouchInput { longClick() }
        assertEquals(1, picks.one)
        onNodeWithTag("face-view").assertDoesNotExist()
    }

    @Test fun theMenuOffersAddOrReplaceAndRemove() = runComposeUiTest {
        val picks = Picks()
        show(withPhoto = false, picks)
        menu()
        onNodeWithText("Add photo").assertExists()
        onNodeWithText("Replace photo").assertDoesNotExist()
        onNodeWithTag("menu-photo-remove").assertDoesNotExist()
        onNodeWithTag("menu-photo-view").assertDoesNotExist()
        onNodeWithTag("menu-photo-pick").performClick()
        assertEquals(1, picks.one)
    }

    @Test fun theMenuOffersReplaceAndRemoveWithAPhoto() = runComposeUiTest {
        val picks = Picks()
        show(withPhoto = true, picks)
        menu()
        onNodeWithText("Replace photo").assertExists()
        onNodeWithText("Add photo").assertDoesNotExist()
        onNodeWithTag("menu-photo-remove").assertExists()
        onNodeWithTag("menu-photo-pick").performClick()
        assertEquals(1, picks.one)
    }

    @Test fun theMenuOffersViewWithAPhoto() = runComposeUiTest {
        val events = mutableListOf<String>()
        show(withPhoto = true, Picks(), events)
        menu()
        onNodeWithTag("menu-photo-view").performClick()
        assertEquals(listOf("view"), events)
        onNodeWithTag("menu-photo-view").assertDoesNotExist()
    }

    @Test fun removeAsksFirst() = runComposeUiTest {
        val events = mutableListOf<String>()
        show(withPhoto = true, Picks(), events)
        menu()
        onNodeWithTag("menu-photo-remove").performClick()
        onNodeWithText("Remove Sam's photo?").assertExists()
        assertEquals(emptyList(), events)
        onNodeWithTag("confirm-cancel").performClick()
        assertEquals(emptyList(), events)
        onNodeWithText("Remove Sam's photo?").assertDoesNotExist()
        menu()
        onNodeWithTag("menu-photo-remove").performClick()
        onNodeWithTag("confirm-delete").performClick()
        assertEquals(listOf("remove"), events)
    }

    @Test fun withoutAPickerNothingOffersOne() = runComposeUiTest {
        val events = mutableListOf<String>()
        // No photo: the face does nothing and the menu has no Add.
        show(withPhoto = false, picks = null, events)
        onNodeWithTag("person-face").assertDoesNotExist()
        menu()
        onNodeWithText("Add photo").assertDoesNotExist()
        onNodeWithTag("menu-photo-pick").assertDoesNotExist()
    }

    @Test fun withoutAPickerAPhotoCanStillBeViewedAndRemoved() = runComposeUiTest {
        val events = mutableListOf<String>()
        show(withPhoto = true, picks = null, events)
        face().performClick()
        assertEquals(listOf("view"), events)
        face().performTouchInput { longClick() }
        onNodeWithTag("face-view").assertExists()
        onNodeWithTag("face-replace").assertDoesNotExist()
        onNodeWithTag("face-remove").assertExists()
    }

    @Test fun withoutAPickerTheMenuHasNoReplaceEither() = runComposeUiTest {
        show(withPhoto = true, picks = null)
        menu()
        onNodeWithTag("menu-photo-pick").assertDoesNotExist()
        onNodeWithTag("menu-photo-remove").assertExists()
    }

    @Test fun theFaceNamesItsActions() = runComposeUiTest {
        show(withPhoto = true)
        face().assertHasClickAction()
        val withPhoto = face().fetchSemanticsNode().config
        assertEquals("Photo of Sam", withPhoto[SemanticsProperties.ContentDescription].single())
        assertEquals("View photo", withPhoto[SemanticsActions.OnClick].label)
        assertEquals("Photo options", withPhoto[SemanticsActions.OnLongClick].label)
        // It is big enough to hit.
        val size = face().getBoundsInRoot()
        assertTrue(size.right - size.left >= 48.dp && size.bottom - size.top >= 48.dp, "$size")
    }

    @Test fun theFaceWithoutAPhotoNamesAdding() = runComposeUiTest {
        show(withPhoto = false)
        val config = face().fetchSemanticsNode().config
        assertEquals("Photo of Sam", config[SemanticsProperties.ContentDescription].single())
        assertEquals("Add photo", config[SemanticsActions.OnClick].label)
    }
}

package com.lattice.features.people

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.ui.text.UiText
import androidx.compose.ui.test.hasText
import kotlin.test.Test
import com.lattice.features.people.page.Recreation

private val LABELS = listOf(RelationshipLabel(1, "Family", "family", 0), RelationshipLabel(4, "Neighbour", null, 3))
private val CATEGORIES = listOf(DetailCategory(1, "Notes", "notes", 0, false), DetailCategory(4, "Hobbies", null, 1, false))

/** One screen, two tabs (#170): it opens on the route's tab, switches by tap or swipe, and keeps the open tab. */
@OptIn(ExperimentalTestApi::class)
class LabelsAndCategoriesContentTest {
    @Test fun opensOnTheRoutesTab() {
        runComposeUiTest {
            setContent { OrganizeHost(PeopleOrganizeTab.LABELS, LABELS, categories = CATEGORIES) }
            onNodeWithText("Labels & categories").assertExists()
            onNodeWithTag("organize-tab-labels").assertIsSelected()
            onNodeWithTag("labels-add").assertIsDisplayed()
            // Both tabs stay composed (so either can show a message); the other is off screen.
            onNodeWithTag("categories-add").assertIsNotDisplayed()
        }
        runComposeUiTest {
            setContent { OrganizeHost(PeopleOrganizeTab.CATEGORIES, LABELS, categories = CATEGORIES) }
            onNodeWithTag("organize-tab-categories").assertIsSelected()
            onNodeWithTag("categories-add").assertIsDisplayed()
            onNodeWithTag("labels-add").assertIsNotDisplayed()
        }
    }

    @Test fun aTapOrASwipeSwitchesTabs() = runComposeUiTest {
        setContent { OrganizeHost(PeopleOrganizeTab.LABELS, LABELS, categories = CATEGORIES) }
        onNodeWithTag("organize-tab-categories").performClick()
        waitForIdle()
        onNodeWithTag("categories-add").assertExists()
        onNodeWithTag("organize-tab-categories").assertIsSelected()
        onNodeWithTag("organize-pager").performTouchInput { swipeRight() }
        waitForIdle()
        onNodeWithTag("labels-add").assertExists()
        onNodeWithTag("organize-tab-labels").assertIsSelected()
    }

    @Test fun theOpenTabSurvivesRecreation() = runComposeUiTest {
        val recreation = Recreation()
        setContent { recreation.Host { OrganizeHost(PeopleOrganizeTab.LABELS, LABELS, categories = CATEGORIES) } }
        onNodeWithTag("organize-tab-categories").performClick()
        waitForIdle()
        recreation.recreate(this)
        onNodeWithTag("organize-tab-categories").assertIsSelected()
        onNodeWithTag("categories-add").assertExists()
    }

    /** Review Focus 3: rotation with the rename dialog open on Categories brings back the tab and the dialog. */
    @Test fun theOpenDialogSurvivesRecreationOnTheCategoriesTab() = runComposeUiTest {
        val recreation = Recreation()
        setContent { recreation.Host { OrganizeHost(PeopleOrganizeTab.LABELS, LABELS, categories = CATEGORIES) } }
        onNodeWithTag("organize-tab-categories").performClick()
        waitForIdle()
        onNodeWithTag(RENAME_HOBBIES).performClick()
        waitForIdle()
        recreation.recreate(this)
        onNodeWithTag("organize-tab-categories").assertIsSelected()
        onNodeWithTag("name-field").assertTextContains("Hobbies")
    }

    @Test fun aTabsMessageShowsInTheScreensSnackbar() = runComposeUiTest {
        setContent { OrganizeHost(PeopleOrganizeTab.CATEGORIES, LABELS, categories = CATEGORIES, categoryMessage = UiText.Raw("Could not save.")) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Could not save.")).fetchSemanticsNodes().size == 1 }
    }

    /** CodeRabbit on #182: a message from the tab not on screen still shows at once. */
    @Test fun theOtherTabsMessageShowsWithoutSwitching() = runComposeUiTest {
        setContent { OrganizeHost(PeopleOrganizeTab.CATEGORIES, LABELS, labelMessage = UiText.Raw("Could not delete."), categories = CATEGORIES) }
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Could not delete.")).fetchSemanticsNodes().size == 1 }
    }

    private companion object {
        /** What opens Hobbies' rename dialog. */
        const val RENAME_HOBBIES = "category-4"
    }
}

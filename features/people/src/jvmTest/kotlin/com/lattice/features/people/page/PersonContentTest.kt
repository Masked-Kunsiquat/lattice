package com.lattice.features.people.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.insights.PersonLine
import com.lattice.core.data.model.CategoryDetails
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.repository.StayInTouchView
import com.lattice.core.data.search.PersonFilter
import com.lattice.core.data.search.SearchFilter
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.people.PersonUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalTestApi::class)
class PersonContentTest {
    private fun ComposeUiTest.show(
        state: PersonUiState,
        actions: PersonActions = RecordingActions(),
        opened: MutableList<Long> = mutableListOf(),
        tall: Boolean = false,
    ) = showPerson(state, actions, openedEntries = opened, tall = tall)

    @Test fun sectionsInSpecOrder() = runComposeUiTest {
        show(
            state(
                dates = listOf(BIRTHDAY),
                categories = listOf(
                    CategoryDetails(NOTES, listOf(detail(1, NOTES.id, "New job at the bakery"))),
                    CategoryDetails(LIKES, listOf(detail(2, LIKES.id, "Spicy food"))),
                ),
                openGifts = listOf(gift(1, "That cookbook", GiftStatus.IDEA, "Birthday")),
                links = listOf(PersonLinkView(1, 2, "Jo", "mom", "child")),
                stayInTouch = StayInTouchView(3, LocalDate(2026, 11, 28), LocalDate(2026, 12, 19), false),
            ),
            tall = true,
        )
        val tags =
            listOf("section-tiles", "section-about", "date-1", "about-category-1", "about-category-2", "section-gifts", "section-stay-in-touch", "section-tabs")
        onNode(hasText("Gift ideas") and hasAnyAncestor(hasTestTag("section-gifts"))).assertExists()
        val tops = tags.map { onNodeWithTag(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "section tops $tops")
        assertEquals(tops.size, tops.toSet().size)
        onNodeWithText("Birthday · Mar 14 (in 100 days) · turns 37", substring = true).assertExists()
        onNodeWithText("Stay in touch: every 3 weeks · next by Dec 19").assertExists()
    }

    /** Nothing noted yet: one line instead of a stack of empty sections; "+" holds the rest (#129). */
    @Test fun aNewPersonSeesOneAboutLine() = runComposeUiTest {
        val categories = listOf(NOTES, LIKES, DISLIKES).map { CategoryDetails(it, emptyList()) }
        show(state(categories = categories))
        onNodeWithTag("about-empty").assertTextEquals("Birthdays, notes, likes… Tap + to add the first.")
        onNodeWithText("Add a date").assertDoesNotExist()
        onNodeWithText("Add to Notes").assertDoesNotExist()
        onNodeWithText("Dates").assertDoesNotExist()
        onNodeWithTag("about-add").assertContentDescriptionEquals("Add to About").performClick()
        onNodeWithTag("about-add-date").assertTextEquals("Date")
        onNodeWithTag("about-add-category-1").assertTextEquals("Notes")
        onNodeWithTag("about-add-category-2").assertTextEquals("Likes")
        onNodeWithTag("about-add-category-3").assertTextEquals("Dislikes")
        onNodeWithTag("about-add-gift").assertTextEquals("Gift idea")
        onNodeWithTag("about-manage-categories").assertTextEquals("Manage categories")
    }

    @Test fun aCategoryFromThePlusMenuOpensItsDialog() = runComposeUiTest {
        val actions = RecordingActions()
        show(state(), actions)
        openAbout("about-add-category-2")
        onNodeWithText("Add to Likes").assertExists()
        onNodeWithTag("detail-text").performTextReplacement("Spicy food")
        onNodeWithText("Save").performClick()
        waitForIdle()
        assertEquals(listOf("addDetail(2,Spicy food)"), actions.calls)
    }

    /** Likes and Dislikes are chips; one noted from an entry shows ↗ and its dialog opens the entry. */
    @Test fun likesAreChipsAndASourcedChipOpensItsEntry() = runComposeUiTest {
        val opened = mutableListOf<Long>()
        show(
            state(
                categories = listOf(
                    CategoryDetails(LIKES, listOf(detail(5, LIKES.id, "Spicy food", sourceEntryId = 42, sourceDate = TODAY), detail(6, LIKES.id, "Jazz"))),
                ),
            ),
            opened = opened,
        )
        onNodeWithTag("about-category-2").assertTextEquals("LIKES")
        onNodeWithTag("detail-6").assertTextEquals("Jazz")
        onNodeWithTag("detail-source-5").assertDoesNotExist()
        // The ↗ is drawn, not read: the chip says where it came from instead.
        onNodeWithTag("detail-5").assertTextEquals("Spicy food")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "From your entry")).performClick()
        onNodeWithTag("detail-open-entry").assertTextEquals("Open entry").performClick()
        waitForIdle()
        assertEquals(listOf(42L), opened)
        onNodeWithTag("detail-text").assertDoesNotExist()
    }

    @Test fun aChipWithoutASourceHasNoOpenEntry() = runComposeUiTest {
        show(state(categories = listOf(CategoryDetails(LIKES, listOf(detail(6, LIKES.id, "Jazz"))))))
        onNodeWithTag("detail-6").performClick()
        onNodeWithTag("detail-open-entry").assertDoesNotExist()
    }

    @Test fun detailWithSourceShowsLinkAndOpensEntry() = runComposeUiTest {
        val opened = mutableListOf<Long>()
        show(
            state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job", sourceEntryId = 42, sourceDate = TODAY))))),
            opened = opened,
        )
        onNodeWithText("from your entry · Dec 4 ›").performClick()
        waitForIdle()
        assertEquals(listOf(42L), opened)
    }

    @Test fun aSourceFromAnEarlierYearShowsTheYear() = runComposeUiTest {
        val lastYear = LocalDate(TODAY.year - 1, 3, 9)
        show(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job", sourceEntryId = 42, sourceDate = lastYear))))))
        onNodeWithText("from your entry · Mar 9, ${lastYear.year} ›").assertExists()
    }

    @Test fun anOpenDialogAndItsTextSurviveRecreation() = runComposeUiTest {
        val recreation = Recreation()
        showPerson(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))), recreation = recreation)
        onNodeWithTag("detail-5").performClick()
        onNodeWithTag("detail-text").performTextReplacement("New job at the bakery")
        recreation.recreate(this)
        onNodeWithTag("detail-text").assertTextContains("New job at the bakery")
    }

    @Test fun aSaveFinishingAfterRecreationClosesTheRestoredDialog() = runComposeUiTest {
        val recreation = Recreation()
        val parked = mutableListOf<(Boolean) -> Unit>()
        val actions = object : PersonActions by RecordingActions() {
            override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
                parked += onDone
            }
        }
        showPerson(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))), actions, recreation = recreation)
        onNodeWithTag("detail-5").performClick()
        onNodeWithTag("detail-text").performTextReplacement("New job at the bakery")
        onNodeWithText("Save").performClick()
        // Rotated while the write runs: the dialog comes back, then the write finishes.
        recreation.recreate(this)
        onNodeWithTag("detail-text").assertExists()
        // The restored dialog still waits for the save that is running (#139).
        onNodeWithText("Save").assertIsNotEnabled()
        runOnIdle { parked.single()(true) }
        onNodeWithTag("detail-text").assertDoesNotExist()
    }

    /** A rename that finishes after a rotation closes the restored dialog (#141). */
    @Test fun aRenameFinishingAfterRecreationClosesTheRestoredDialog() = runComposeUiTest {
        val recreation = Recreation()
        val parked = mutableListOf<(Boolean) -> Unit>()
        val actions = object : PersonActions by RecordingActions() {
            override fun save(name: String, handle: String, onDone: (Boolean) -> Unit) {
                parked += onDone
            }
        }
        showPerson(state(), actions, recreation = recreation)
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("Edit").performClick()
        onNodeWithTag("person-name").performTextReplacement("Samuel")
        onNodeWithText("Save").performClick()
        recreation.recreate(this)
        onNodeWithText("Edit person").assertExists()
        onNodeWithText("Save").assertIsNotEnabled()
        runOnIdle { parked.single()(true) }
        onNodeWithText("Edit person").assertDoesNotExist()
    }

    @Test fun aLateSaveDoesNotCloseALaterDialog() = runComposeUiTest {
        val parked = mutableListOf<(Boolean) -> Unit>()
        val actions = object : PersonActions by RecordingActions() {
            override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
                parked += onDone
            }
        }
        showPerson(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"), detail(6, NOTES.id, "Plays chess"))))), actions)
        onNodeWithTag("detail-5").performClick()
        onNodeWithText("Save").performClick()
        onNodeWithText("Cancel").performClick()
        onNodeWithTag("detail-6").performClick()
        runOnIdle { parked.single()(true) }
        onNodeWithTag("detail-text").assertTextContains("Plays chess")
    }

    @Test fun savesFinishingOutOfOrderDuringRecreationStillCloseTheOpenDialog() = runComposeUiTest {
        val recreation = Recreation()
        val parked = mutableListOf<(Boolean) -> Unit>()
        val actions = object : PersonActions by RecordingActions() {
            override fun editDetail(id: Long, text: String, categoryId: Long, onDone: (Boolean) -> Unit) {
                parked += onDone
            }
        }
        showPerson(
            state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"), detail(6, NOTES.id, "Plays chess"))))),
            actions,
            recreation = recreation,
        )
        // Save one detail, leave its dialog, save another: both writes are still running.
        onNodeWithTag("detail-5").performClick()
        onNodeWithText("Save").performClick()
        onNodeWithText("Cancel").performClick()
        onNodeWithTag("detail-6").performClick()
        onNodeWithText("Save").performClick()
        recreation.recreate(this)
        onNodeWithTag("detail-text").assertTextContains("Plays chess")
        // The open dialog's save finishes first, the older one right after, before the page looks.
        runOnIdle {
            parked[1](true)
            parked[0](true)
        }
        onNodeWithTag("detail-text").assertDoesNotExist()
    }

    @Test fun detailWithoutSourceShowsNoLink() = runComposeUiTest {
        show(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))))
        onNodeWithText("New job").assertExists()
        onNodeWithText("from your entry", substring = true).assertDoesNotExist()
        onNodeWithTag("detail-source-5").assertDoesNotExist()
    }

    @Test fun giftStepsIdeaBoughtGiven() = runComposeUiTest {
        val actions = RecordingActions()
        show(
            state(
                openGifts = listOf(gift(1, "Cookbook", GiftStatus.IDEA), gift(2, "Scarf", GiftStatus.BOUGHT)),
                giftHistory = listOf(gift(3, "Board game", GiftStatus.GIVEN, "Christmas")),
            ),
            actions,
        )
        onNodeWithTag("gift-step-1").assertTextContains("Mark bought").performClick()
        onNodeWithTag("gift-step-2").assertTextContains("Mark given").performClick()
        waitForIdle()
        assertEquals(listOf("setGiftStatus(1,BOUGHT)", "setGiftStatus(2,GIVEN)"), actions.calls)
        // Given gifts fold away under "Given · 1"; open, they show with no step.
        onNodeWithTag("gift-3").assertDoesNotExist()
        onNodeWithTag("gifts-given").assertExists()
        onNodeWithText("Given · 1").performClick()
        onNodeWithTag("gift-3").assertExists()
        onNodeWithTag("gift-step-3").assertDoesNotExist()
    }

    @Test fun noGiftsCardWithoutGifts() = runComposeUiTest {
        show(state())
        onNodeWithTag("section-gifts").assertDoesNotExist()
        onNodeWithText("Gift ideas").assertDoesNotExist()
    }

    @Test fun theGiftsCardsPlusAddsAGift() = runComposeUiTest {
        val actions = RecordingActions()
        show(state(openGifts = listOf(gift(1, "Cookbook", GiftStatus.IDEA))), actions)
        onNodeWithContentDescription("Add to Gift ideas").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextCount("Add a gift idea") >= 1 }
    }

    /** On a phone-wide screen the three tiles keep one height, whichever caption wraps (#129 review). */
    @Test fun theTilesShareOneHeight() = runComposeUiTest {
        val page = state(lastWith = LocalDate(2026, 1, 10)).page!!
        setContent { LatticeTheme { Box(Modifier.width(360.dp)) { StatTiles(page, TODAY, PersonLine.Thin(9), onWith = {}) } } }
        val heights = listOf("tile-last-with", "tile-days-with", "tile-mood").map { onNodeWithTag(it).getBoundsInRoot().let { it.bottom - it.top } }
        assertEquals(1, heights.toSet().size, "heights $heights")
    }

    @Test fun theMenuAddsAGiftIdea() = runComposeUiTest {
        show(state())
        onNodeWithContentDescription("More").performClick()
        onNodeWithTag("menu-add-gift").assertTextEquals("Gift idea…").performClick()
        onNodeWithText("Add a gift idea").assertExists()
    }

    @Test fun theMenuEditsThePerson() = runComposeUiTest {
        show(state())
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("Edit").performClick()
        onNodeWithText("Edit person").assertExists()
    }

    @Test fun theMenuArchivesThePerson() = runComposeUiTest {
        val actions = RecordingActions()
        show(state(), actions)
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("Archive").performClick()
        waitForIdle()
        assertEquals(listOf("setArchived(true)"), actions.calls)
    }

    /** Typed changes are not dropped by leaving for the entry: Open entry waits until they are saved or undone. */
    @Test fun openEntryWaitsWhileTheDetailIsEdited() = runComposeUiTest {
        show(state(categories = listOf(CategoryDetails(LIKES, listOf(detail(5, LIKES.id, "Spicy food", sourceEntryId = 42, sourceDate = TODAY))))))
        onNodeWithTag("detail-5").performClick()
        onNodeWithTag("detail-open-entry").assertIsEnabled()
        onNodeWithTag("detail-text").performTextReplacement("Spicy noodles")
        onNodeWithTag("detail-open-entry").assertIsNotEnabled()
    }

    /** Moving a detail to another category is an unsaved change too (#138 review). */
    @Test fun openEntryWaitsWhileTheCategoryIsChanged() = runComposeUiTest {
        show(
            state(
                categories = listOf(
                    CategoryDetails(NOTES, emptyList()),
                    CategoryDetails(LIKES, listOf(detail(5, LIKES.id, "Spicy food", sourceEntryId = 42, sourceDate = TODAY))),
                ),
            ),
        )
        onNodeWithTag("detail-5").performClick()
        onNode(hasText("Notes") and hasAnyAncestor(isDialog())).performClick()
        onNodeWithTag("detail-open-entry").assertIsNotEnabled()
        onNode(hasText("Likes") and hasAnyAncestor(isDialog())).performClick()
        onNodeWithTag("detail-open-entry").assertIsEnabled()
    }

    /** "+ Label" reads as what it does; a category heading reads as written, not spelled out. */
    @Test fun headerAndHeadingsReadWell() = runComposeUiTest {
        show(state(categories = listOf(CategoryDetails(LIKES, listOf(detail(6, LIKES.id, "Jazz"))))))
        onNodeWithTag("add-label").assertContentDescriptionEquals("Add label")
        onNodeWithTag("about-category-2").assertContentDescriptionEquals("Likes")
    }

    /** "Days with" scrolls the page down to the With them list (#129). */
    @Test fun aTileScrollsToTheTabs() = runComposeUiTest {
        val notes = (1L..25L).map { detail(it, NOTES.id, "Note $it") }
        show(state(categories = listOf(CategoryDetails(NOTES, notes))))
        onNodeWithTag("section-tabs").assertDoesNotExist()
        onNodeWithTag("tile-days-with").performClick()
        waitForIdle()
        onNodeWithTag("section-tabs").assertIsDisplayed()
    }

    @Test fun deletePersonDialogSaysWhatIsLost() = runComposeUiTest {
        show(state())
        onNodeWithText("⋮").assertDoesNotExist() // an icon now (#123)
        onNodeWithContentDescription("More").performClick()
        onNodeWithText("Delete").performClick()
        onNodeWithText("Their details, dates, gifts, labels, links and stay-in-touch reminder are deleted too.", substring = true).assertExists()
        onNodeWithText("Their entries are kept.", substring = true).assertExists()
    }

    @Test fun deleteDetailAsksFirst() = runComposeUiTest {
        val actions = RecordingActions()
        show(state(categories = listOf(CategoryDetails(NOTES, listOf(detail(5, NOTES.id, "New job"))))), actions)
        onNodeWithTag("detail-5").performClick()
        onNodeWithTag("detail-delete").performClick()
        onNodeWithText("Delete this detail?").assertExists()
        onNodeWithTag("confirm-cancel").performClick()
        waitForIdle()
        onNodeWithText("Delete this detail?").assertDoesNotExist()
        assertTrue(actions.calls.isEmpty(), "calls ${actions.calls}")

        // Cancel goes back to the detail's dialog; delete again and confirm.
        onNodeWithTag("detail-delete").performClick()
        onNodeWithTag("confirm-delete").performClick()
        waitForIdle()
        assertEquals(listOf("deleteDetail(5)"), actions.calls)
    }

    @Test fun giftHintShownWhenGivenBefore() = runComposeUiTest {
        show(state(), RecordingActions(given = listOf("a", "b", "c")))
        openAbout("about-add-gift")
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextCount("You've given Sam: a, b, c") == 1 }
    }

    @Test fun noGiftHintWhenNothingGiven() = runComposeUiTest {
        show(state(), RecordingActions())
        openAbout("about-add-gift")
        waitForIdle()
        onNodeWithText("You've given", substring = true).assertDoesNotExist()
    }

    @Test fun birthdayHeadsUpPrefillsThree() = runComposeUiTest {
        show(state())
        openAbout("about-add-date")
        onNodeWithTag("date-heads-up").assertTextContains("0")
        onNodeWithText("Birthday").performClick()
        onNodeWithTag("date-heads-up").assertTextContains("3")
    }

    @Test fun anEditedHeadsUpSurvivesALabelChange() = runComposeUiTest {
        show(state())
        openAbout("about-add-date")
        onNodeWithTag("date-heads-up").performTextReplacement("10")
        onNodeWithText("Birthday").performClick()
        onNodeWithTag("date-heads-up").assertTextContains("10")
        onNodeWithTag("date-label").performTextReplacement("Name day")
        onNodeWithTag("date-heads-up").assertTextContains("10")
    }

    private fun ComposeUiTest.openAbout(item: String) {
        onNodeWithTag("about-add").performClick()
        onNodeWithTag(item).performClick()
    }

    private fun ComposeUiTest.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size

    /** Shows the page with [line] and opens the mood tile's sheet, where the full sentence lives (#129). */
    private fun ComposeUiTest.showLine(line: PersonLine) {
        showPerson(state(), moodLine = line)
        onNodeWithTag("tile-mood").performClick()
    }

    /** The spec's sentences, word for word (#58). */
    @Test fun aHoldingLineReadsInFull() = runComposeUiTest {
        showLine(PersonLine.Holds(22, 0.5, 0.1, 0.9))
        onNodeWithText("Days with them tend to go with better mood: about +0.5 of a face (likely +0.1 to +0.9) · 22 days").assertExists()
    }

    /** #126: a tiny difference that holds never reads "+0.0". */
    @Test fun aTinyLineShowsTwoDecimals() = runComposeUiTest {
        showLine(PersonLine.Holds(22, 0.04, 0.01, 0.07))
        onNodeWithText("Days with them tend to go with better mood: about +0.04 of a face (likely +0.01 to +0.07) · 22 days").assertExists()
    }

    @Test fun aWorseLineSaysWorse() = runComposeUiTest {
        showLine(PersonLine.Holds(22, -0.5, -0.9, -0.1))
        onNodeWithText("Days with them tend to go with worse mood: about \u22120.5 of a face (likely \u22120.9 to \u22120.1) · 22 days").assertExists()
    }

    @Test fun anUnclearLineReads() = runComposeUiTest {
        showLine(PersonLine.Unclear(22))
        onNodeWithText("No clear difference in mood on days with them · 22 days").assertExists()
    }

    @Test fun aThinLineSaysHowMany() = runComposeUiTest {
        showLine(PersonLine.Thin(9))
        onNodeWithText("Not enough days yet (9 of 14)").assertExists()
    }

    @Test fun noLineForNone() = runComposeUiTest {
        showLine(PersonLine.None)
        onNode(hasText("No check-ins with them yet.") and hasAnyAncestor(hasTestTag("mood-sheet"))).assertExists()
        onNodeWithText("tend to go with", substring = true).assertDoesNotExist()
        onNodeWithText("Not enough days", substring = true).assertDoesNotExist()
        onNodeWithText("No clear difference", substring = true).assertDoesNotExist()
    }

    /** The line never claims a cause, in any state. */
    @Test fun theLineNeverSaysCauses() {
        val lines = listOf(PersonLine.Holds(22, 0.5, 0.1, 0.9), PersonLine.Holds(22, -0.5, -0.9, -0.1), PersonLine.Unclear(22), PersonLine.Thin(9))
        for (line in lines) {
            runComposeUiTest {
                showLine(line)
                onNodeWithText("causes", substring = true, ignoreCase = true).assertDoesNotExist()
                onNodeWithText("makes you", substring = true, ignoreCase = true).assertDoesNotExist()
            }
        }
    }

    /** Three numbers at a glance: last with, distinct days with, and the mood of those days (#129). */
    @Test fun theTilesReadLastWithDaysWithAndMood() = runComposeUiTest {
        val yesterday = LocalDate(2026, 12, 3)
        val history = listOf(withEntry(1, yesterday), withEntry(2, yesterday), withEntry(3, LocalDate(2026, 11, 20)))
        showPerson(state(withHistory = history, lastWith = yesterday), moodLine = PersonLine.Holds(22, 0.5, 0.1, 0.9))
        onNodeWithContentDescription("Last with: Yesterday").assertExists()
        onNodeWithContentDescription("Days with: 2").assertExists()
        onNodeWithContentDescription("Mood those days: +0.5").assertExists()
    }

    /** Unclear and thin never look like a result (#129). */
    @Test fun anUnclearMoodTileShowsNoNumber() = runComposeUiTest {
        showPerson(state(), moodLine = PersonLine.Unclear(22))
        onNodeWithContentDescription("Mood those days: \u2248 0").assertExists()
    }

    @Test fun aThinMoodTileSaysWhatIsNeeded() = runComposeUiTest {
        showPerson(state(), moodLine = PersonLine.Thin(9))
        onNodeWithContentDescription("Mood those days: 14 days needed").assertExists()
    }

    @Test fun aBrandNewPersonSeesStartingPoints() = runComposeUiTest {
        showPerson(state())
        onNodeWithContentDescription("Last with: Never").assertExists()
        onNodeWithContentDescription("Days with: 0").assertExists()
        onNodeWithContentDescription("Mood those days: no days yet").assertExists()
        onNodeWithTag("add-label").assertExists()
    }

    /** "Last with" and "Days with" lead to the With them list. */
    @Test fun aTileOpensTheWithTab() = runComposeUiTest {
        showPerson(state())
        onNodeWithText("Mentioned (0)").performScrollTo().performClick()
        onNodeWithText("Not mentioned in any entry yet.").assertExists()
        onNodeWithTag("tile-days-with").performScrollTo().performClick()
        onNodeWithText("No check-ins with them yet.").assertExists()
    }

    /** The tabs show the last few times; older ones are a tap away in search (#129). */
    @Test fun aTabShowsItsNewestFive() = runComposeUiTest {
        showPerson(state(withHistory = entries(8)), tall = true)
        (1..5).forEach { onNodeWithText("Entry $it").assertExists() }
        onNodeWithText("Entry 6").assertDoesNotExist()
        onNodeWithTag("see-all-with").assertTextEquals("See all 8 in search")
    }

    @Test fun eachTabSeesAllWithItsOwnFilter() = runComposeUiTest {
        val searched = mutableListOf<SearchFilter>()
        showPerson(state(withHistory = entries(8), mentionedIn = entries(7, prefix = "Mention")), searched = searched)
        val list = onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasTestTag("see-all-with"))
        onNodeWithTag("see-all-with").performClick()
        list.performScrollToNode(hasText("Mentioned (7)"))
        onNodeWithText("Mentioned (7)").performClick()
        list.performScrollToNode(hasTestTag("see-all-mentioned"))
        // The Mentioned tab shows its own newest five, not the With tab's.
        (1..5).forEach { onNodeWithText("Mention $it").assertExists() }
        onNodeWithText("Mention 6").assertDoesNotExist()
        onNodeWithText("Entry 1").assertDoesNotExist()
        onNodeWithTag("see-all-mentioned").assertTextEquals("See all 7 in search").performClick()
        waitForIdle()
        assertEquals(
            listOf(
                SearchFilter(people = listOf(PersonFilter(1, PersonFilter.How.WITH))),
                SearchFilter(people = listOf(PersonFilter(1, PersonFilter.How.MENTIONED))),
            ),
            searched,
        )
    }

    /** TalkBack calls it a button, and it is a full touch target. */
    @Test fun theSeeAllRowIsAButton() = runComposeUiTest {
        showPerson(state(withHistory = entries(8)), tall = true)
        onNodeWithTag("see-all-with").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val bounds = onNodeWithTag("see-all-with").getBoundsInRoot()
        assertTrue(bounds.bottom - bounds.top >= 48.dp, "height ${bounds.bottom - bounds.top}")
    }

    @Test fun exactlyFiveShowsNoSeeAll() = runComposeUiTest {
        showPerson(state(withHistory = entries(5)), tall = true)
        (1..5).forEach { onNodeWithText("Entry $it").assertExists() }
        onNodeWithTag("see-all-with").assertDoesNotExist()
    }
}

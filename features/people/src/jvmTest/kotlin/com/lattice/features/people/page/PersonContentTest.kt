package com.lattice.features.people.page

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.db.entities.PersonEntity
import com.lattice.core.data.db.entities.PersonHandleEntity
import com.lattice.core.data.model.CategoryDetails
import com.lattice.core.data.model.Detail
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.model.Gift
import com.lattice.core.data.model.PersonDate
import com.lattice.core.data.model.PersonDateView
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.model.PersonMemory
import com.lattice.core.data.model.PersonPage
import com.lattice.core.data.model.Relationships
import com.lattice.core.data.repository.StayInTouchView
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.people.PersonUiState
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

private val TODAY = LocalDate(2026, 12, 4)
private val T0 = Instant.parse("2026-12-04T12:00:00Z")
private val NOTES = DetailCategory(1, "Notes", "notes", 0, false)
private val LIKES = DetailCategory(2, "Likes", "likes", 1, false)

private fun detail(id: Long, categoryId: Long, text: String, sourceEntryId: Long? = null, sourceDate: LocalDate? = null) =
    Detail(id, 1, categoryId, text, sourceEntryId, sourceDate, T0, T0)

private fun gift(id: Long, text: String, status: GiftStatus, occasion: String? = null) =
    Gift(id, 1, text, occasion, status, null, null)

private fun state(
    dates: List<PersonDateView> = emptyList(),
    categories: List<CategoryDetails> = listOf(CategoryDetails(NOTES, emptyList()), CategoryDetails(LIKES, emptyList())),
    openGifts: List<Gift> = emptyList(),
    giftHistory: List<Gift> = emptyList(),
    links: List<PersonLinkView> = emptyList(),
    stayInTouch: StayInTouchView? = null,
) = PersonUiState(
    page = PersonPage(
        person = PersonEntity(id = 1, displayName = "Sam", createdAt = T0.toEpochMilliseconds()),
        handles = listOf(PersonHandleEntity(personId = 1, handle = "sam", isPrimary = true)),
        withHistory = emptyList(),
        mentionedIn = emptyList(),
        lastWith = null,
    ),
    memory = PersonMemory(dates, categories, openGifts, giftHistory),
    relationships = Relationships(emptyList(), links),
    stayInTouch = stayInTouch,
    loaded = true,
)

private val BIRTHDAY = PersonDateView(PersonDate(1, 1, "Birthday", 3, 14, 1990, true, 3), LocalDate(2027, 3, 14), 100, 37)

/** Records every call; [givenBefore] answers with [given]. */
private class RecordingActions(private val given: List<String> = emptyList()) : PersonActions {
    val calls = mutableListOf<String>()
    override fun save(name: String, handle: String, onSaved: () -> Unit) { calls += "save($name,$handle)" }
    override fun clearEditError() {}
    override fun setArchived(archived: Boolean) { calls += "setArchived($archived)" }
    override fun delete() { calls += "delete" }
    override fun addDetail(categoryId: Long, text: String, onDone: () -> Unit) { calls += "addDetail($categoryId,$text)" }
    override fun editDetail(id: Long, text: String, categoryId: Long, onDone: () -> Unit) { calls += "editDetail($id,$text,$categoryId)" }
    override fun deleteDetail(id: Long) { calls += "deleteDetail($id)" }
    override fun addDate(label: String, month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?, onDone: () -> Unit) {
        calls += "addDate($label,$month,$day,$year,$repeatsYearly,$headsUpDays)"
    }
    override fun editDate(id: Long, label: String, month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?, onDone: () -> Unit) {
        calls += "editDate($id)"
    }
    override fun deleteDate(id: Long) { calls += "deleteDate($id)" }
    override fun addGift(text: String, occasion: String?, onDone: () -> Unit) { calls += "addGift($text,$occasion)" }
    override fun editGift(id: Long, text: String, occasion: String?, status: GiftStatus, boughtOn: LocalDate?, givenOn: LocalDate?, onDone: () -> Unit) {
        calls += "editGift($id)"
    }
    override fun setGiftStatus(id: Long, status: GiftStatus) { calls += "setGiftStatus($id,$status)" }
    override fun setGiftDate(id: Long, boughtOn: LocalDate?, givenOn: LocalDate?) { calls += "setGiftDate($id)" }
    override fun deleteGift(id: Long) { calls += "deleteGift($id)" }
    override suspend fun givenBefore(): List<String> = given
}

@OptIn(ExperimentalTestApi::class)
class PersonContentTest {
    /**
     * [tall] lays the page out 2400dp high so the lazy list composes every section; nodes below
     * the 768px test window can then be measured but not clicked, so only the order test uses it.
     */
    private fun ComposeUiTest.show(
        state: PersonUiState,
        actions: PersonActions = RecordingActions(),
        opened: MutableList<Long> = mutableListOf(),
        tall: Boolean = false,
    ) {
        setContent {
            LatticeTheme {
                Box(if (tall) Modifier.wrapContentHeight(Alignment.Top, unbounded = true).requiredHeight(2400.dp) else Modifier) {
                    PersonContent(
                        state = state,
                        actions = actions,
                        today = TODAY,
                        editError = null,
                        message = null,
                        onMessageShown = {},
                        onOpenEntry = { opened += it },
                        onOpenPerson = {},
                        onBack = {},
                    )
                }
            }
        }
    }

    @Test fun sectionsInSpecOrder() = runComposeUiTest {
        show(
            state(
                dates = listOf(BIRTHDAY),
                categories = listOf(
                    CategoryDetails(NOTES, listOf(detail(1, NOTES.id, "New job at the bakery"))),
                    CategoryDetails(LIKES, listOf(detail(2, LIKES.id, "Spicy food"))),
                ),
                openGifts = listOf(gift(1, "That cookbook", GiftStatus.IDEA, "Birthday")),
                links = listOf(PersonLinkView(1, 2, "Jo", "mom")),
                stayInTouch = StayInTouchView(3, LocalDate(2026, 11, 28), LocalDate(2026, 12, 19), false),
            ),
            tall = true,
        )
        val tags = listOf("section-dates", "section-category-1", "section-category-2", "section-gifts", "section-relationships", "section-stay-in-touch", "section-tabs")
        val tops = tags.map { onNodeWithTag(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops, "section tops $tops")
        assertEquals(tops.size, tops.toSet().size)
        onNodeWithText("Birthday · Mar 14 (in 100 days) · turns 37", substring = true).assertExists()
        onNodeWithText("Stay in touch: every 3 weeks · last with Nov 28").assertExists()
    }

    @Test fun emptySectionShowsOnlyAddRow() = runComposeUiTest {
        show(state())
        onNodeWithText("+ Add a date").assertExists()
        onNodeWithText("+ Add to Notes").assertExists()
        onNodeWithText("+ Add to Likes").assertExists()
        onNodeWithText("+ Add a gift idea").assertExists()
        // No separate header or header "+ Add" for an empty section.
        onNodeWithText("Dates").assertDoesNotExist()
        onNodeWithTag("add-dates").assertDoesNotExist()
        onNodeWithText("Gifts").assertDoesNotExist()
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
        onNodeWithTag("gift-step-3").assertDoesNotExist()
        waitForIdle()
        assertEquals(listOf("setGiftStatus(1,BOUGHT)", "setGiftStatus(2,GIVEN)"), actions.calls)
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
        onNodeWithText("+ Add a gift idea").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTextCount("You've given Sam: a, b, c") == 1 }
    }

    @Test fun noGiftHintWhenNothingGiven() = runComposeUiTest {
        show(state(), RecordingActions())
        onNodeWithText("+ Add a gift idea").performClick()
        waitForIdle()
        onNodeWithText("You've given", substring = true).assertDoesNotExist()
    }

    @Test fun birthdayHeadsUpPrefillsThree() = runComposeUiTest {
        show(state())
        onNodeWithText("+ Add a date").performClick()
        onNodeWithTag("date-heads-up").assertTextContains("0")
        onNodeWithText("Birthday").performClick()
        onNodeWithTag("date-heads-up").assertTextContains("3")
    }

    private fun ComposeUiTest.onAllNodesWithTextCount(text: String): Int =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
}

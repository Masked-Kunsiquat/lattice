package com.lattice.features.people

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.reminders.DateItem
import com.lattice.core.data.reminders.TodayItem
import com.lattice.core.data.reminders.TodayPlan
import com.lattice.core.data.reminders.TouchItem
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.people.today.TodayView
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class PeopleListContentTest {
    private val today = LocalDate(2026, 12, 4)

    private fun view(vararg items: TodayItem) = TodayView(TodayPlan(items.toList(), items.toList(), emptyList()), today)

    private fun person(id: Long, name: String, handle: String, last: LocalDate? = null, archived: Boolean = false) =
        PersonSummary(id, name, handle, lastWith = last, archived = archived)

    private fun state(
        active: List<PersonSummary> = emptyList(),
        archived: List<PersonSummary> = emptyList(),
        labels: List<RelationshipLabel> = emptyList(),
        labelFilter: Long? = null,
        searching: Boolean = false,
        anyone: Boolean = active.isNotEmpty() || archived.isNotEmpty(),
    ) = PeopleListUiState(active, archived, labels, labelFilter, loaded = true, today = today, searching = searching, anyone = anyone)

    private fun androidx.compose.ui.test.ComposeUiTest.show(
        state: PeopleListUiState,
        search: String = "",
        todayView: TodayView? = null,
        onSearch: (String) -> Unit = {},
        onOpenPerson: (Long) -> Unit = {},
        onOpenToday: () -> Unit = {},
    ) = setContent {
        LatticeTheme {
            PeopleListContent(state, search, todayView, onSearch, {}, onOpenPerson, onOpenToday, {})
        }
    }

    @Test fun aRowReadsAsOneButtonAndOpensThePerson() = runComposeUiTest {
        val opened = mutableListOf<Long>()
        show(state(active = listOf(person(3, "Sam Lee", "sam", LocalDate(2026, 12, 1)))), onOpenPerson = { opened += it })
        onNodeWithText("Sam Lee", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("@sam", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("3 days ago", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("person-row-3").assertContentDescriptionEquals("Sam Lee, @sam, last with 3 days ago").performClick()
        assertEquals(listOf(3L), opened)
    }

    private val birthday = DateItem(1, 7, "Sam", "Birthday", LocalDate(2026, 12, 7), 3, null, emptyList())
    private val touch = TouchItem(8, "Alex", 2, null, LocalDate(2026, 12, 4), null)

    @Test fun theTodayCardSummarisesDueItems() = runComposeUiTest {
        var opened = 0
        show(state(active = listOf(person(1, "Sam", "sam"))), todayView = view(birthday, touch), onOpenToday = { opened++ })
        onNodeWithText("Today · 2 reminders", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("🎂 Birthday · Sam, in 3 days · ☎ Stay in touch · Alex", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("people-today-card").performClick()
        assertEquals(1, opened)
    }

    @Test fun aPastDateReadsOnItsDate() = runComposeUiTest {
        val past = DateItem(2, 9, "Ana", "Diwali", LocalDate(2026, 12, 2), -2, null, emptyList())
        show(state(active = listOf(person(1, "Sam", "sam"))), todayView = view(past))
        onNodeWithText("📅 Diwali · Ana, on Dec 2", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun theCardHidesWhileSearchingOrWithNothingDue() = runComposeUiTest {
        show(state(active = listOf(person(1, "Sam", "sam")), searching = true), search = "sa", todayView = view(birthday))
        onNodeWithTag("people-today-card").assertDoesNotExist()
        onNodeWithTag("people-today").assertIsDisplayed()
    }

    @Test fun noCardWithNothingDue() = runComposeUiTest {
        show(state(active = listOf(person(1, "Sam", "sam"))), todayView = view())
        onNodeWithTag("people-today-card").assertDoesNotExist()
        onNodeWithTag("people-today").assertIsDisplayed()
    }

    /** Today's plan may arrive before the people: the search field must still be on screen once they load, not scrolled above it. */
    @Test fun theSearchFieldIsOnScreenWhenThePeopleLoadAfterTheCard() = runComposeUiTest {
        var st by mutableStateOf(PeopleListUiState(today = today))
        val touch = TouchItem(8, "Alex", 2, null, today, null)
        setContent { LatticeTheme { PeopleListContent(st, "", view(touch), {}, {}, {}, {}, {}) } }
        waitForIdle()
        // Nothing is shown before the list loads, so nothing is later inserted above what's on screen.
        onNodeWithTag("people-today-card").assertDoesNotExist()
        st = state(active = listOf(person(1, "Sam", "sam"), person(8, "Alex", "alex")))
        waitForIdle()
        onNodeWithTag("people-search").assertIsDisplayed()
        onNodeWithTag("people-today-card").assertIsDisplayed()
    }

    @Test fun searchingShowsArchivedMatchesAndTheFoldComesBack() = runComposeUiTest {
        val old = person(5, "Lee Ann", "leeann", archived = true)
        var st by mutableStateOf(state(active = listOf(person(1, "Sam", "sam")), archived = listOf(old)))
        val opened = mutableListOf<Long>()
        setContent {
            LatticeTheme {
                PeopleListContent(st, "", null, {}, {}, { opened += it }, {}, {})
            }
        }
        onNodeWithTag("people-archived-fold").assertIsDisplayed()
        onNodeWithTag("person-row-5").assertDoesNotExist()
        st = state(archived = listOf(old), searching = true, anyone = true)
        waitForIdle()
        onNodeWithTag("people-archived-heading").assertIsDisplayed()
        onNodeWithText("Archived (1)").assertIsDisplayed()
        onNodeWithTag("person-row-5").performClick()
        assertEquals(listOf(5L), opened)
        st = state(active = listOf(person(1, "Sam", "sam")), archived = listOf(old))
        waitForIdle()
        onNodeWithTag("people-archived-fold").assertIsDisplayed()
        onNodeWithTag("person-row-5").assertDoesNotExist()
    }

    @Test fun anOpenFoldStaysOpenAfterASearchIsCleared() = runComposeUiTest {
        val old = person(5, "Lee Ann", "leeann", archived = true)
        var st by mutableStateOf(state(archived = listOf(old), anyone = true))
        setContent { LatticeTheme { PeopleListContent(st, "", null, {}, {}, {}, {}, {}) } }
        onNodeWithTag("people-archived-fold").performClick()
        onNodeWithTag("person-row-5").assertIsDisplayed()
        st = state(archived = listOf(old), searching = true, anyone = true)
        waitForIdle()
        st = state(archived = listOf(old), anyone = true)
        waitForIdle()
        onNodeWithTag("person-row-5").assertIsDisplayed()
    }

    @Test fun noOneMatches() = runComposeUiTest {
        show(state(searching = true, anyone = true), search = "zzz")
        onNodeWithText("No one matches.").assertIsDisplayed()
        onNodeWithTag("people-search").assertIsDisplayed()
    }

    @Test fun noOneMatchesWithALabelFilterToo() = runComposeUiTest {
        val label = RelationshipLabel(2, "Friend", null, 1)
        show(state(labels = listOf(label), labelFilter = 2, searching = true, anyone = true), search = "zzz")
        onNodeWithText("No one matches.").assertIsDisplayed()
        onNodeWithTag("filter-all").assertIsDisplayed()
    }

    @Test fun noPeopleHidesSearchAndChips() = runComposeUiTest {
        show(state(labels = listOf(RelationshipLabel(2, "Friend", null, 1)), anyone = false))
        onNodeWithText("No people yet. Add someone to keep track of when you last saw them.").assertIsDisplayed()
        onNodeWithTag("people-search").assertDoesNotExist()
        onNodeWithTag("filter-all").assertDoesNotExist()
    }

    @Test fun clearSearchEmptiesTheField() = runComposeUiTest {
        val searches = mutableListOf<String>()
        show(state(active = listOf(person(1, "Sam", "sam")), searching = true), search = "sam", onSearch = { searches += it })
        onNodeWithTag("people-search-clear").performClick()
        assertEquals(listOf(""), searches)
    }
}

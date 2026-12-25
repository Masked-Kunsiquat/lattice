package com.lattice.features.people

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.SavedStateHandle
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.theme.LatticeTheme
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

/** The check-in's people picker (#199). */
@OptIn(ExperimentalTestApi::class)
class PeoplePickerTest {
    private val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
    private val db: LatticeDatabase = inMemoryLatticeDatabase()
    private val people = PeopleRepository(db, JournalRepository(db, clock, InMemoryPhotoStore()), clock)
    private var done: List<Long>? = null

    @AfterTest fun close() = db.close()

    private fun add(name: String): Long = runBlocking { (people.create(name, name.lowercase()) as DataResult.Success).data }

    private fun ComposeUiTest.open(initial: Set<Long> = emptySet()) {
        val vm = PeopleListViewModel(people, RelationshipRepository(db), SavedStateHandle(), clock)
        setContent { LatticeTheme { PeoplePickerScreen(initial, onDone = { done = it }, onBack = {}, viewModel = vm) } }
        waitUntil(timeoutMillis = 10_000) { vm.state.value.loaded }
    }

    private fun ComposeUiTest.waitForTag(tag: String) =
        waitUntil(timeoutMillis = 10_000) { onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun everyoneIsListedAtOnceAndSeveralCanBeTicked() {
        val (ana, bo, cy) = listOf("Ana", "Bo", "Cy").map(::add)
        runComposeUiTest {
            open(initial = setOf(ana))
            waitForTag("person-row-$cy")
            onNodeWithTag("person-row-$ana").assertIsOn()
            onNodeWithTag("person-row-$bo").assertIsOff().performClick()
            onNodeWithTag("person-row-$cy").performClick()
            onNodeWithTag("person-row-$ana").performClick().assertIsOff()
            onNodeWithTag("picker-done").assertTextEquals("Done · 2 people").performClick()
            assertEquals(listOf(bo, cy), done)
        }
    }

    @Test fun someoneNotFoundIsAddedByNameTickedAndShown() {
        add("Ana")
        runComposeUiTest {
            open()
            waitForTag("people-search")
            onNodeWithTag("people-search").performTextInput("Zoe Kim")
            waitForTag("picker-add-named")
            onNodeWithText("Add “Zoe Kim”").performClick()
            onNodeWithTag("person-handle").assertExists()
            onNodeWithText("Save").performClick()
            val zoe = runBlocking { people.people().first { it.size == 2 } }.single { it.displayName == "Zoe Kim" }
            assertEquals("zoekim", zoe.handle)
            // The search that hid everyone else is gone, and she is ticked.
            waitForTag("person-row-${zoe.id}")
            onNodeWithTag("person-row-${zoe.id}").assertIsOn()
            onNodeWithTag("picker-done").performClick()
            assertEquals(listOf(zoe.id), done)
        }
    }

    @Test fun onlyTheCheckInsOwnArchivedPeopleAreOffered() = runComposeUiTest {
        fun archived(id: Long, name: String) = PersonSummary(id, name, name.lowercase(), lastWith = null, archived = true)
        val state = PeopleListUiState(archived = listOf(archived(8, "Old"), archived(9, "Gone")), loaded = true, today = LocalDate(2026, 12, 4), anyone = true)
        setContent {
            LatticeTheme {
                PeoplePickerContent(state, "", initial = setOf(8), ticked = setOf(8), onSearch = {
                }, onSort = {}, onLabelFilter = {}, onToggle = {}, onAdd = {}, onDone = {}, onBack = {})
            }
        }
        onNodeWithTag("person-row-8").assertIsOn()
        onNodeWithTag("person-row-9").assertDoesNotExist()
    }

    @Test fun theRouteCarriesWhoIsMarked() {
        assertEquals(setOf(3L, 12L), PeoplePickerDestination(listOf(3L, 12L)).ids)
        assertEquals(emptySet(), PeoplePickerDestination(emptyList()).ids)
    }
}

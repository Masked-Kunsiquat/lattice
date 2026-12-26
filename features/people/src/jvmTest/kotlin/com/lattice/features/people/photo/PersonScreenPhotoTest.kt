package com.lattice.features.people.photo

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.insights.InsightsRepository
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonMemoryRepository
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.data.repository.RelationshipRepository
import com.lattice.core.data.repository.ReminderRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.core.ui.photos.LocalPhotoPicker
import com.lattice.core.ui.photos.PhotoPicker
import com.lattice.core.ui.photos.PickedPhotoInbox
import com.lattice.core.ui.theme.LatticeTheme
import com.lattice.features.people.PersonScreen
import com.lattice.features.people.PersonViewModel
import com.lattice.features.people.TestViewModels
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class PersonScreenPhotoTest {
    private lateinit var db: LatticeDatabase
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val viewModels = TestViewModels()
    private val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
    }

    @AfterTest fun tearDown() {
        viewModels.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private val inbox = PickedPhotoInbox()

    /** Whoever opened the picker last. */
    private var asked: String? = null
    private var shown by mutableStateOf(true)

    /** Shows Sam's page while [shown], as the app does: its saved state outlives it. */
    private fun androidx.compose.ui.test.ComposeUiTest.showSam() {
        val store = InMemoryPhotoStore()
        val journal = JournalRepository(db, clock, store)
        val people = PeopleRepository(db, journal, clock)
        val sam = runBlocking { withTimeout(10_000) { (people.create("Sam", "sam") as DataResult.Success).data } }
        val person = viewModels.track(
            PersonViewModel(
                people,
                journal,
                PersonMemoryRepository(db, clock),
                RelationshipRepository(db),
                ReminderRepository(db, clock),
                InsightsRepository(db),
                clock,
            ),
        )
        val photo = viewModels.track(PersonPhotoViewModel(PersonPhotoRepository(db, journal, store)))

        setContent {
            LatticeTheme {
                val saved = rememberSaveableStateHolder()
                CompositionLocalProvider(LocalPhotoPicker provides PhotoPicker({}, { asked = it }, inbox)) {
                    if (shown) {
                        saved.SaveableStateProvider("sam") {
                            PersonScreen(
                                id = sam,
                                onOpenEntry = {},
                                onOpenPerson = {},
                                onBack = {},
                                onManageLabels = {},
                                onManageCategories = {},
                                onSearch = {},
                                onViewPhoto = {},
                                viewModel = person,
                                photoViewModel = photo,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.openPicker(): String {
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTagExists("person-face") }
        onNodeWithTag("person-face").performClick()
        return checkNotNull(asked)
    }

    private fun picked() = listOf<suspend () -> ByteArray>({ byteArrayOf(1, 2, 3) })

    /** The crop takes the page's place, and the page comes back as it was left: here, on its second tab. */
    @Test fun thePageKeepsItsTabBehindTheCrop() = runComposeUiTest {
        showSam()
        val owner = openPicker()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("Mentioned (0)").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Mentioned (0)").performClick().assertIsSelected()
        inbox.deliver(owner, picked())
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTagExists("photo-save") }
        onNodeWithText("Mentioned (0)").assertDoesNotExist()
        onNodeWithContentDescription("Back").performClick()
        onNodeWithText("Mentioned (0)").assertIsSelected()
    }

    /** A photo picked while Android recreated the activity waits in the inbox; the page, back again, takes it. */
    @Test fun aPickDeliveredBeforeThePageIsBackStillOpensTheCrop() = runComposeUiTest {
        showSam()
        val owner = openPicker()
        shown = false
        waitForIdle()
        inbox.deliver(owner, picked())
        shown = true
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTagExists("photo-save") }
        onNodeWithText("Photo of Sam").assertExists()
        onNodeWithTag("photo-save").assertExists()
    }

    /** A check-in opened over the picker, say: what was picked there is not Sam's. */
    @Test fun aPhotoPickedElsewhereNeverBecomesTheirs() = runComposeUiTest {
        showSam()
        openPicker()
        inbox.deliver("another screen", picked())
        waitForIdle()
        onNodeWithTag("photo-save").assertDoesNotExist()
        onNodeWithTag("person-face").assertExists()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTagExists(tag: String) =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
}

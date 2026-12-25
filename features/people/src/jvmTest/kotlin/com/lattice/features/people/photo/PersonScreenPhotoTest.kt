package com.lattice.features.people.photo

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.time.Instant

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

    /** A photo picked while Android recreated the activity waits in the inbox; the page, back again, takes it. */
    @Test fun aPickDeliveredBeforeThePageIsBackStillOpensTheCrop() = runComposeUiTest {
        val store = InMemoryPhotoStore()
        val journal = JournalRepository(db, clock, store)
        val people = PeopleRepository(db, journal, clock)
        val sam = runBlocking { withTimeout(10_000) { (people.create("Sam", "sam") as DataResult.Success).data } }
        val person = viewModels.track(
            PersonViewModel(people, PersonMemoryRepository(db, clock), RelationshipRepository(db), ReminderRepository(db, clock), InsightsRepository(db), clock),
        )
        val photo = viewModels.track(PersonPhotoViewModel(PersonPhotoRepository(db, journal, store)))

        val inbox = PickedPhotoInbox()
        inbox.deliver(listOf<suspend () -> ByteArray>({ byteArrayOf(1, 2, 3) }))

        setContent {
            LatticeTheme {
                CompositionLocalProvider(LocalPhotoPicker provides PhotoPicker({}, {}, inbox)) {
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
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTagExists("photo-save") }
        onNodeWithText("Photo of Sam").assertExists()
        onNodeWithTag("photo-save").assertExists()
    }

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTagExists(tag: String) =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
}

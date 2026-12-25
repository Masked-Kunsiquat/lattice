package com.lattice.features.people.photo

import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.testing.inMemoryLatticeDatabase
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.SquareCrop
import com.lattice.core.data.photos.StoredPhoto
import com.lattice.core.data.repository.JournalRepository
import com.lattice.core.data.repository.PeopleRepository
import com.lattice.core.data.repository.PersonPhotoRepository
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.DataResult
import com.lattice.features.people.TestViewModels
import com.lattice.features.people.english
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalCoroutinesApi::class)
class PersonPhotoViewModelTest {
    /** Holds `addSquare` at [gate] until it is released, and counts the calls. */
    private class GatedStore(val inner: InMemoryPhotoStore) : PhotoStore by inner {
        var gate: CompletableDeferred<Unit>? = null
        var squares = 0

        override suspend fun addSquare(bytes: ByteArray, crop: SquareCrop): DataResult<StoredPhoto> {
            squares++
            gate?.await()
            return inner.addSquare(bytes, crop)
        }
    }

    private lateinit var db: LatticeDatabase
    private lateinit var inner: InMemoryPhotoStore
    private lateinit var store: GatedStore
    private lateinit var photos: PersonPhotoRepository
    private lateinit var vm: PersonPhotoViewModel
    private var sam = 0L
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val viewModels = TestViewModels()
    private val crop = SquareCrop(0.1f, 0f, 0.8f)

    @BeforeTest fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = inMemoryLatticeDatabase()
        inner = InMemoryPhotoStore()
        store = GatedStore(inner)
        val clock = FixedAppClock(Instant.parse("2026-12-04T12:00:00Z"))
        val journal = JournalRepository(db, clock, store)
        photos = PersonPhotoRepository(db, journal, store)
        sam = (await { PeopleRepository(db, journal, clock).create("Sam", "sam") } as DataResult.Success).data
        vm = viewModels.track(PersonPhotoViewModel(photos))
        vm.open(sam)
    }

    @AfterTest fun tearDown() {
        viewModels.clear(scope)
        db.close()
        Dispatchers.resetMain()
    }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun pick(bytes: ByteArray = byteArrayOf(1, 2, 3)) = listOf<suspend () -> ByteArray>({ bytes })

    /** Writes finish on another thread: waits until [state] holds. */
    private fun settled(state: (PersonPhotoUiState) -> Boolean = { it.stage == Stage.None }) {
        await { vm.state.first(state) }
    }

    private fun cropping(): Stage.Cropping = assertIs<Stage.Cropping>(vm.state.value.stage)

    @Test fun aPickOpensTheCrop() {
        vm.onPicked(pick())
        val stage = cropping()
        assertEquals(100, stage.preview.width)
        assertEquals(80, stage.preview.height)
        assertEquals(false, stage.saving)
        assertNull(vm.state.value.message)
    }

    @Test fun savingStoresItAndCloses() {
        vm.onPicked(pick())
        vm.save(crop)
        settled()
        assertNotNull(await { photos.photos.first() }[sam])
        assertNull(vm.state.value.message)
    }

    @Test fun cancellingStoresNothing() {
        vm.onPicked(pick())
        vm.cancel()
        assertEquals(Stage.None, vm.state.value.stage)
        assertTrue(await { photos.photos.first() }.isEmpty())
        assertEquals(0, store.squares)
        // The picked bytes are gone too: saving now does nothing.
        vm.save(crop)
        assertEquals(0, store.squares)
    }

    @Test fun aPhotoThatCannotBeReadSaysSo() {
        vm.onPicked(listOf({ throw IOException("gone") }))
        assertEquals(Stage.None, vm.state.value.stage)
        assertEquals("This photo can't be added.", vm.state.value.message.english())
    }

    /** A blocking read that fails only after Back must not close the crop of the next pick. */
    @Test fun aReadThatFailsAfterBackSaysNothing() {
        val fail = CompletableDeferred<Unit>()
        vm.onPicked(
            listOf({
                withContext(NonCancellable) { fail.await() }
                throw IOException("late")
            }),
        )
        assertEquals(Stage.Reading, vm.state.value.stage)
        vm.cancel()
        vm.onPicked(pick())
        cropping()
        fail.complete(Unit)
        cropping()
        assertNull(vm.state.value.message)
    }

    @Test fun aPhotoTheStoreRefusesSaysSo() {
        inner.fail = true
        vm.onPicked(pick())
        assertEquals(Stage.None, vm.state.value.stage)
        assertEquals("This photo can't be added.", vm.state.value.message.english())
        vm.messageShown()
        assertNull(vm.state.value.message)
    }

    @Test fun aFailedSaveKeepsTheCrop() {
        // The person is gone by the time of the save.
        val gone = viewModels.track(PersonPhotoViewModel(photos)).also { it.open(sam + 99) }
        gone.onPicked(pick())
        gone.save(crop)
        await { gone.state.first { it.message != null } }
        val stage = assertIs<Stage.Cropping>(gone.state.value.stage)
        assertEquals(false, stage.saving)
        assertNotNull(gone.state.value.message)
        assertEquals("Could not save the photo.", gone.state.value.message.english())
        // A new try is allowed, and the failed one left no file.
        assertEquals(listOf(), await { photos.photos.first() }.keys.toList())
        assertEquals(inner.deleted.size, 1)
    }

    @Test fun aSecondSaveWhileSavingDoesNothing() {
        vm.onPicked(pick())
        store.gate = CompletableDeferred()
        vm.save(crop)
        assertEquals(true, cropping().saving)
        vm.save(crop)
        vm.cancel()
        assertEquals(1, store.squares)
        // Cancel is ignored while saving, too: the crop is still there.
        assertEquals(true, cropping().saving)
        store.gate!!.complete(Unit)
        settled()
        assertEquals(1, store.squares)
        assertNotNull(await { photos.photos.first() }[sam])
    }

    @Test fun anotherPickWhileCroppingIsIgnored() {
        vm.onPicked(pick(byteArrayOf(1)))
        val first = cropping()
        vm.onPicked(pick(byteArrayOf(2, 2)))
        assertTrue(cropping() === first)
    }

    @Test fun removingTakesThePhotoAway() {
        vm.onPicked(pick())
        vm.save(crop)
        settled()
        assertNotNull(await { photos.photos.first() }[sam])
        vm.remove()
        await { photos.photos.first { sam !in it } }
        assertNull(vm.state.value.message)
    }
}

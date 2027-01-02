package com.lattice.core.data.search

import com.lattice.core.data.backup.BackupRepository
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.repository.RepoFixture
import com.lattice.core.data.repository.ok
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import shared.base.result.DataResult
import shared.meaning.MEANING_SIZE
import shared.meaning.SharedTextModel
import shared.meaning.TextModel
import shared.meaning.TextModelSource

/** Related entries (#73), with a model that knows three subjects by their words. */
class MeaningRepositoryTest {
    private val f = RepoFixture()
    private val fake = Subjects()
    private val search = SearchRepository(f.db, f.journal)
    private val meanings = meanings(fake)

    private fun meanings(source: TextModelSource) = MeaningRepository(f.db, f.journal, SharedTextModel(source))

    private class Subjects(override val id: String = "subjects") : TextModelSource {
        val read = mutableListOf<String>()
        var closed = 0
        var onRead: suspend (String) -> Unit = {}
        private val subjects = listOf(setOf("tired", "exhausted", "sleep"), setOf("rain", "storm", "wet"), setOf("mira", "nadia"))

        override suspend fun open() = object : TextModel {
            override suspend fun read(text: String): FloatArray {
                onRead(text)
                read += text
                val words = text.lowercase().split(Regex("\\W+"))
                return FloatArray(MEANING_SIZE).also { n -> subjects.forEachIndexed { i, s -> n[i] = words.count { it in s }.toFloat() } }
            }

            override fun close() {
                closed++
            }
        }
    }

    @AfterTest fun tearDown() = f.close()

    private suspend fun write(text: String, id: Long? = null) = ok(f.journal.saveEntry(id, EntryDraft(text, null)))

    private suspend fun related(text: String, filter: SearchFilter = SearchFilter()) = ok(meanings.related(filter.copy(text = text)))

    @Test fun entriesAreFoundByMeaningAndNeverTwice() = runTest {
        val tired = write("So tired today")
        write("The storm came")
        val both = write("Exhausted, no sleep")
        ok(meanings.readNew())
        assertEquals(listOf(tired), ok(search.search(SearchFilter(text = "tired"))).map { it.id })
        assertEquals(both, related("tired").first().item.id)
        assertTrue(related("tired").none { it.item.id == tired })
        assertEquals(emptyList(), related("  "))
        assertEquals(emptyList(), related("..."))
    }

    @Test fun theClosestPartOfALongEntryIsShown() = runTest {
        val long = "Work was fine and lunch was fine too. ".repeat(8)
        write(long + "Then the storm soaked us all.")
        ok(meanings.readNew())
        val found = related("rain").single()
        assertTrue("storm" in found.item.text.substring(found.part))
        assertTrue(found.part.first > 0)
    }

    @Test fun theOtherFiltersHoldForRelatedEntriesToo() = runTest {
        val sam = ok(f.people.create("Sam", "sam"))
        write("The storm came")
        val withSam = write("A wet day, @sam laughed")
        ok(meanings.readNew())
        val filter = SearchFilter(people = listOf(PersonFilter(sam, PersonFilter.How.MENTIONED)))
        assertEquals(listOf(withSam), related("rain", filter).map { it.item.id })
    }

    @Test fun tenEntriesWithTheWordsAreEnough() = runTest {
        write("The storm came")
        repeat(ENOUGH_WITH_WORDS - 1) { write("rain $it") }
        ok(meanings.readNew())
        assertEquals(1, related("rain").size)
        write("rain again")
        assertEquals(emptyList(), related("rain"))
    }

    @Test fun atMostFiveAreShown() = runTest {
        repeat(8) { write("storm $it") }
        ok(meanings.readNew())
        assertEquals(5, related("rain").size)
    }

    @Test fun theSameTextIsShownOnce() = runTest {
        repeat(12) { write("storm") }
        val last = write("Storm")
        val other = write("A wet day")
        ok(meanings.readNew())
        assertEquals(setOf(last, other), related("rain").map { it.item.id }.toSet())
    }

    @Test fun onlyNewAndChangedEntriesAreRead() = runTest {
        val first = write("The storm came")
        write("So tired")
        assertEquals(MeaningProgress(0, 2), meanings.progress().first())
        ok(meanings.readNew())
        assertEquals(MeaningProgress(2, 2), meanings.progress().first())
        fake.read.clear()
        ok(meanings.readNew())
        assertEquals(emptyList<String>(), fake.read)

        write("No sleep at all", first)
        // Not ready again yet, so it isn't found by what it said before.
        assertEquals(emptyList(), related("rain").filter { it.item.id == first })
        fake.read.clear()
        ok(meanings.readNew())
        assertEquals(listOf("No sleep at all"), fake.read)
        assertEquals(3, fake.closed)
    }

    @Test fun aNewNameIsReadAgain() = runTest {
        val id = ok(f.people.create("Nadia", "friend"))
        write("Tea with @friend")
        write("The storm came")
        ok(meanings.readNew())
        assertTrue("Tea with Nadia" in fake.read)
        fake.read.clear()
        ok(f.people.rename(id, "Mira", "friend"))
        ok(meanings.readNew())
        assertEquals(listOf("Tea with Mira"), fake.read)
    }

    @Test fun whatChangesWhileReadingIsReadToo() = runTest {
        val gone = write("The storm came")
        write("So tired")
        var once = true
        fake.onRead = {
            if (once) {
                once = false
                ok(f.journal.delete(gone))
                write("No sleep")
            }
        }
        ok(meanings.readNew())
        assertEquals(MeaningProgress(2, 2), meanings.progress().first())
        assertTrue("No sleep" in fake.read)
    }

    @Test fun oneThatCannotBeReadKeepsNoOtherFromIt() = runTest {
        repeat(15) { write("storm $it") }
        fake.onRead = { if (it == "storm 2") error("no memory") }
        assertIs<DataResult.Error>(meanings.readNew())
        // Neither the newer ones nor the older ones wait for it.
        assertEquals(MeaningProgress(14, 15), meanings.progress().first())
        assertEquals(1, fake.closed)
        fake.onRead = {}
        ok(meanings.readNew())
        assertTrue(meanings.progress().first().isDone)
    }

    @Test fun theModelStaysClosedWhileNothingIsReady() = runTest {
        write("The storm came")
        assertEquals(emptyList(), related("rain"))
        assertEquals(0, fake.closed)
    }

    @Test fun aChangedTextIsForgottenAtOnce() = runTest {
        val id = write("The storm came")
        ok(meanings.readNew())
        write("", id)
        assertEquals(emptyList(), f.db.meaningDao().page("subjects/parts-1", 0, 10).map { it.entryId })
        assertEquals(MeaningProgress(0, 0), meanings.progress().first())
    }

    /** The edit drops the old numbers, and a read that began before it must not bring them back. */
    @Test fun aTextChangedWhileItIsReadLeavesNothingOfTheOldOne() = runTest {
        val id = write("The storm came")
        fake.onRead = { if (it == "The storm came") write("So tired", id) else error("no memory") }
        assertIs<DataResult.Error>(meanings.readNew())
        assertEquals(emptyList(), f.db.meaningDao().page("subjects/parts-1", 0, 10).map { it.entryId })
    }

    @Test fun waitingTellsAnEditFromTheEditBefore() = runTest {
        val id = write("The storm came")
        val first = meanings.waiting().first()
        ok(meanings.readNew())
        assertEquals(emptySet(), meanings.waiting().first())
        write("So tired", id)
        assertEquals(1, meanings.waiting().first().size)
        assertTrue(meanings.waiting().first() != first)
    }

    @Test fun anotherModelReadsEverythingAgain() = runTest {
        write("The storm came")
        ok(meanings.readNew())
        val newer = meanings(Subjects("newer"))
        assertEquals(MeaningProgress(0, 1), newer.progress().first())
        assertEquals(emptyList(), ok(newer.related(SearchFilter(text = "rain"))))
        ok(newer.readNew())
        assertEquals(1, ok(newer.related(SearchFilter(text = "rain"))).size)
    }

    @Test fun aRestoredJournalIsReadAgain() = runTest {
        write("The storm came")
        ok(meanings.readNew())
        val backup = BackupRepository(f.db, f.clock)
        ok(backup.replaceAll(backup.snapshot()))
        assertEquals(MeaningProgress(0, 1), meanings.progress().first())
        ok(meanings.readNew())
        assertEquals(1, related("rain").size)
    }

    @Test fun anEntryWithNothingToReadIsReady() = runTest {
        write("🙂")
        ok(meanings.readNew())
        assertTrue(meanings.progress().first().isDone)
        assertEquals(emptyList(), related("rain"))
    }
}

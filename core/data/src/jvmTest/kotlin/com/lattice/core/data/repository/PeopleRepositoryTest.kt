package com.lattice.core.data.repository

import com.lattice.core.data.model.CheckInDraft
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.model.WithPerson
import com.lattice.core.data.mood.Mood
import com.lattice.core.data.testing.InMemoryPhotoStore
import com.lattice.core.data.time.FixedAppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class PeopleRepositoryTest {

    private lateinit var f: RepoFixture
    private val journal get() = f.journal
    private val people get() = f.people
    private var samId = 0L

    @BeforeTest
    fun setUp() = runTest {
        f = RepoFixture()
        samId = ok(people.create("Sam", "sam"))
    }

    @AfterTest
    fun tearDown() = f.close()

    private fun assertInvalid(result: DataResult<*>, problem: InputProblem) {
        assertEquals(problem, assertIs<AppError.ValidationError.Refused>(assertIs<DataResult.Error>(result).throwable).problem)
    }

    private fun assertTaken(result: DataResult<*>) {
        assertIs<AppError.ValidationError.HandleTaken>(assertIs<DataResult.Error>(result).throwable)
    }

    // --- Brief tests ---

    @Test fun creatingPersonLinksEarlierMentions() = runTest {
        ok(journal.saveEntry(null, EntryDraft("Lunch with @jo", null, NOON)))
        val joId = ok(people.create("Jo", "jo"))
        val page = people.page(joId).first()!!
        assertEquals(1, page.mentionedIn.size)
        assertTrue(page.withHistory.isEmpty())
    }

    @Test fun renamedHandleKeepsOldMentions() = runTest {
        ok(journal.saveEntry(null, EntryDraft("@sam", null, NOON)))
        ok(people.rename(samId, "Sam K", "samk"))
        ok(journal.saveEntry(null, EntryDraft("@samk", null, NOON)))
        val page = people.page(samId).first()!!
        assertEquals(2, page.mentionedIn.size)
        assertEquals("Sam K", page.person.displayName)
        assertEquals(listOf("samk" to true, "sam" to false), page.handles.map { it.handle to it.isPrimary })
    }

    @Test fun duplicateHandleRejected() = runTest {
        assertTaken(people.create("Other", "sam"))
        assertTaken(people.create("Other", "SAM"))
    }

    @Test fun deletePersonKeepsEntryText() = runTest {
        val id = ok(journal.saveCheckIn(CheckInDraft(Mood(0.0, null), emptyList(), listOf(WithPerson(samId, null)), "@sam was here")))
        assertIs<DataResult.Success<Unit>>(people.delete(samId))
        val item = journal.item(id).first()!!
        assertEquals("@sam was here", item.text)
        assertTrue(item.mentioned.isEmpty())
        assertTrue(item.withPeople.isEmpty())
        assertNull(people.page(samId).first())
        assertEquals(setOf("sam"), ok(journal.unknownHandles(item.text)))
    }

    // --- Additional coverage ---

    @Test fun invalidNamesAndHandlesRejected() = runTest {
        assertInvalid(people.create(" ", "jo"), InputProblem.NAME_BLANK)
        assertInvalid(people.create("Jo", " "), InputProblem.HANDLE_BLANK)
        assertInvalid(people.create("Jo", "jo-anne"), InputProblem.HANDLE_INVALID)
        assertInvalid(people.create("Jo", "jo anne"), InputProblem.HANDLE_INVALID)
        assertInvalid(people.rename(samId, "", "sam"), InputProblem.NAME_BLANK)
        assertInvalid(people.rename(samId, "Sam", "s.am"), InputProblem.HANDLE_INVALID)
    }

    @Test fun handleIsNormalized() = runTest {
        val id = ok(people.create("  Jo  ", " @Jo_1 "))
        val page = people.page(id).first()!!
        assertEquals("Jo", page.person.displayName)
        assertEquals(listOf("jo_1"), page.handles.map { it.handle })
    }

    @Test fun renameRejectsHandleHeldByAnotherPersonIncludingAlias() = runTest {
        val joId = ok(people.create("Jo", "jo"))
        ok(people.rename(samId, "Sam", "samk")) // "sam" is now Sam's alias
        assertTaken(people.rename(joId, "Jo", "samk"))
        assertTaken(people.rename(joId, "Jo", "sam"))
        assertTaken(people.create("Other", "sam"))
    }

    @Test fun renameBackToOwnAliasMakesItPrimary() = runTest {
        ok(people.rename(samId, "Sam", "samk"))
        ok(people.rename(samId, "Sam", "sam"))
        val handles = people.page(samId).first()!!.handles
        assertEquals(listOf("sam" to true, "samk" to false), handles.map { it.handle to it.isPrimary })
    }

    @Test fun renameLinksEarlierMentionsOfNewHandle() = runTest {
        ok(journal.saveEntry(null, EntryDraft("@samk early", null, NOON)))
        ok(people.rename(samId, "Sam", "samk"))
        assertEquals(1, people.page(samId).first()!!.mentionedIn.size)
    }

    @Test fun mentionRebuildNeverWritesContacts() = runTest {
        ok(journal.saveEntry(null, EntryDraft("@jo", null, NOON)))
        val joId = ok(people.create("Jo", "jo"))
        val page = people.page(joId).first()!!
        assertTrue(page.withHistory.isEmpty())
        assertNull(page.lastWith)
        assertTrue(page.mentionedIn.single().withPeople.isEmpty())
    }

    @Test fun relinkCaseFoldedAscii() = runTest {
        ok(journal.saveEntry(null, EntryDraft("Saw @JO today", null, NOON)))
        val joId = ok(people.create("Jo", "jo"))
        assertEquals(1, people.page(joId).first()!!.mentionedIn.size)
    }

    @Test fun relinkNonAsciiFallback() = runTest {
        ok(journal.saveEntry(null, EntryDraft("Coffee with @ZOË", null, NOON)))
        val zoeId = ok(people.create("Zoë", "zoë"))
        assertEquals(1, people.page(zoeId).first()!!.mentionedIn.size)
    }

    @Test fun relinkHandleWithUnderscore() = runTest {
        ok(journal.saveEntry(null, EntryDraft("@sam_k here", null, NOON)))
        ok(journal.saveEntry(null, EntryDraft("@samxk elsewhere", null, NOON)))
        val samKId = ok(people.create("Sam K", "sam_k"))
        val mentioned = people.page(samKId).first()!!.mentionedIn
        assertEquals(listOf("@sam_k here"), mentioned.map { it.text })
    }

    @Test fun renameOrDeleteMissingPersonIsNotFound() = runTest {
        assertIs<AppError.DatabaseError.NotFound>(assertIs<DataResult.Error>(people.rename(999, "X", "x")).throwable)
        assertIs<AppError.DatabaseError.NotFound>(assertIs<DataResult.Error>(people.delete(999)).throwable)
    }

    @Test fun peopleSortedByLastWithThenName() = runTest {
        val joId = ok(people.create("Jo", "jo"))
        val alId = ok(people.create("Al", "al"))
        val zedId = ok(people.create("Zed", "zed"))
        // Jo seen yesterday, Sam today, Al and Zed never.
        val yesterday = JournalRepository(f.db, FixedAppClock(NOON - 24.hours), InMemoryPhotoStore())
        ok(yesterday.saveCheckIn(CheckInDraft(Mood(0.0, null), emptyList(), listOf(WithPerson(joId, null)), "")))
        ok(journal.saveCheckIn(CheckInDraft(Mood(0.0, null), emptyList(), listOf(WithPerson(samId, null)), "")))
        val list = people.people().first()
        assertEquals(listOf(samId, joId, alId, zedId), list.map { it.id })
        assertEquals(LocalDate(2026, 12, 4), list[0].lastWith)
        assertEquals(LocalDate(2026, 12, 3), list[1].lastWith)
        assertNull(list[2].lastWith)
        assertEquals("sam", list[0].handle)
    }

    @Test fun archivedPersonStaysListedWithFlag() = runTest {
        ok(people.setArchived(samId, true))
        val sam = people.people().first().single()
        assertTrue(sam.archived)
        assertNotNull(people.page(samId).first())
        ok(people.setArchived(samId, false))
        assertTrue(!people.people().first().single().archived)
    }

    @Test fun pageLastWithIsLatestContact() = runTest {
        val yesterday = JournalRepository(f.db, FixedAppClock(NOON - 24.hours), InMemoryPhotoStore())
        ok(yesterday.saveCheckIn(CheckInDraft(Mood(0.0, null), emptyList(), listOf(WithPerson(samId, null)), "")))
        ok(journal.saveCheckIn(CheckInDraft(Mood(0.0, null), emptyList(), listOf(WithPerson(samId, null)), "")))
        val page = people.page(samId).first()!!
        assertEquals(2, page.withHistory.size)
        assertEquals(LocalDate(2026, 12, 4), page.lastWith)
    }
}

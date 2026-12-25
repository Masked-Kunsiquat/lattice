package com.lattice.core.data.repository

import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.model.EntryDraft
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class PersonMemoryRepositoryTest {
    private lateinit var f: RepoFixture
    private val repo get() = f.memory
    private var sam = 0L
    private var notes = 0L

    @BeforeTest
    fun setUp() = runTest {
        f = RepoFixture()
        sam = ok(f.people.create("Sam", "sam"))
        notes = repo.categories().first().single { it.builtinKey == "notes" }.id
    }

    @AfterTest
    fun tearDown() = f.close()

    private suspend fun mem() = repo.memory(sam).first()

    private fun assertInvalid(result: DataResult<*>, problem: InputProblem) {
        val error = assertIs<DataResult.Error>(result)
        assertEquals(problem, assertIs<AppError.ValidationError.Refused>(error.throwable).problem)
    }

    @Test fun detailKeepsItsTextWhenSourceEntryEdited() = runTest {
        val entry = ok(f.journal.saveEntry(null, EntryDraft("Sam likes tea", null, NOON)))
        ok(repo.addDetail(sam, notes, "likes tea", entry))
        ok(f.journal.saveEntry(entry, EntryDraft("Sam likes coffee", null, NOON)))
        val d = mem().categories.single { it.category.id == notes }.details.single()
        assertEquals("likes tea", d.text)
        assertEquals(entry, d.sourceEntryId)
        assertEquals(LocalDate(2026, 12, 4), d.sourceDate)
    }

    @Test fun detailSurvivesSourceDeletionWithNullLink() = runTest {
        val entry = ok(f.journal.saveEntry(null, EntryDraft("Sam likes tea", null, NOON)))
        ok(repo.addDetail(sam, notes, "likes tea", entry))
        ok(f.journal.delete(entry))
        val d = mem().categories.single { it.category.id == notes }.details.single()
        assertEquals("likes tea", d.text)
        assertNull(d.sourceEntryId)
        assertNull(d.sourceDate)
    }

    @Test fun memoryShowsVisibleCategoriesInOrderNewestDetailFirst() = runTest {
        ok(repo.addDetail(sam, notes, "first"))
        ok(repo.addDetail(sam, notes, "second"))
        val m = mem()
        assertEquals(listOf("notes", "likes", "dislikes"), m.categories.map { it.category.builtinKey })
        assertEquals(listOf("second", "first"), m.categories[0].details.map { it.text })
    }

    @Test fun hiddenCategoryIsNotInMemory() = runTest {
        ok(repo.setCategoryHidden(notes, true))
        assertTrue(mem().categories.none { it.category.id == notes })
        assertTrue(repo.categories().first().any { it.id == notes && it.hidden })
    }

    @Test fun builtInCannotBeDeletedButCanBeRenamedAndHidden() = runTest {
        assertInvalid(repo.deleteCategory(notes), InputProblem.CATEGORY_BUILTIN)
        ok(repo.renameCategory(notes, "Memos"))
        ok(repo.setCategoryHidden(notes, true))
        val c = repo.categories().first().single { it.id == notes }
        assertEquals("Memos", c.name)
        assertTrue(c.hidden)
    }

    @Test fun deletingCustomCategoryDeletesItsDetails() = runTest {
        val id = ok(repo.addCategory("Allergies"))
        ok(repo.addDetail(sam, id, "peanuts"))
        assertEquals(1, ok(repo.detailCount(id)))
        ok(repo.deleteCategory(id))
        assertEquals(0, ok(repo.detailCount(id)))
        assertTrue(repo.categories().first().none { it.id == id })
    }

    @Test fun categoryNamesAreUniqueIgnoringCase() = runTest {
        assertInvalid(repo.addCategory("  likes "), InputProblem.CATEGORY_TAKEN)
        assertInvalid(repo.addCategory("  "), InputProblem.CATEGORY_NAME_BLANK)
        val id = ok(repo.addCategory("Allergies"))
        assertInvalid(repo.renameCategory(id, "NOTES"), InputProblem.CATEGORY_TAKEN)
        ok(repo.renameCategory(id, "allergies"))
    }

    @Test fun moveCategoryReorders() = runTest {
        val extra = ok(repo.addCategory("Extra"))
        ok(repo.moveCategory(extra, 0))
        assertEquals("Extra", repo.categories().first().first().name)
        ok(repo.moveCategory(extra, 99))
        assertEquals("Extra", repo.categories().first().last().name)
        assertEquals(listOf(0, 1, 2, 3), repo.categories().first().map { it.sortOrder })
    }

    @Test fun detailsRejectBlankText() = runTest {
        assertInvalid(repo.addDetail(sam, notes, "   "), InputProblem.DETAIL_BLANK)
        val id = ok(repo.addDetail(sam, notes, "x"))
        assertInvalid(repo.editDetail(id, "", notes), InputProblem.DETAIL_BLANK)
    }

    @Test fun dateValidation() = runTest {
        assertInvalid(repo.addDate(sam, " ", 3, 14, null, true, null), InputProblem.DATE_LABEL_BLANK)
        assertInvalid(repo.addDate(sam, "Birthday", 0, 14, null, true, null), InputProblem.MONTH_RANGE)
        assertInvalid(repo.addDate(sam, "Birthday", 13, 14, null, true, null), InputProblem.MONTH_RANGE)
        assertInvalid(repo.addDate(sam, "Birthday", 2, 30, null, true, null), InputProblem.DAY_NOT_IN_MONTH)
        assertInvalid(repo.addDate(sam, "Birthday", 4, 31, null, true, null), InputProblem.DAY_NOT_IN_MONTH)
        assertInvalid(repo.addDate(sam, "Met", 3, 14, null, false, null), InputProblem.DATE_NEEDS_YEAR)
        assertInvalid(repo.addDate(sam, "Birthday", 2, 29, 2027, true, null), InputProblem.DAY_NOT_IN_MONTH)
        assertInvalid(repo.addDate(sam, "Birthday", 3, 14, null, true, 31), InputProblem.HEADS_UP_RANGE)
        assertInvalid(repo.addDate(sam, "Birthday", 3, 14, null, true, -1), InputProblem.HEADS_UP_RANGE)
        ok(repo.addDate(sam, "Birthday", 2, 29, null, true, 30))
        val id = ok(repo.addDate(sam, "Met", 3, 14, 2020, false, null))
        assertInvalid(repo.editDate(id, "Met", 3, 14, null, false, null), InputProblem.DATE_NEEDS_YEAR)
        assertTrue(mem().dates.size == 2)
    }

    @Test fun editDateChecksHeadsUpAndYear() = runTest {
        val id = ok(repo.addDate(sam, "Birthday", 3, 14, 1990, true, 7))
        assertInvalid(repo.editDate(id, "Birthday", 3, 14, 1990, true, 31), InputProblem.HEADS_UP_RANGE)
        assertInvalid(repo.editDate(id, "Birthday", 3, 14, 1990, true, -1), InputProblem.HEADS_UP_RANGE)
        assertInvalid(repo.editDate(id, "Birthday", 3, 14, 0, true, 7), InputProblem.YEAR_INVALID)
        assertInvalid(repo.editDate(id, "Birthday", 3, 14, 10000, true, 7), InputProblem.YEAR_INVALID)
        val date = mem().dates.single().date
        assertEquals(1990, date.year)
        assertEquals(7, date.headsUpDays)
        ok(repo.editDate(id, "Birthday", 3, 14, 9999, true, 0))
    }

    @Test fun editingSomethingMissingIsNotFound() = runTest {
        fun notFound(result: DataResult<*>) = assertIs<AppError.DatabaseError.NotFound>(assertIs<DataResult.Error>(result).throwable)
        notFound(repo.editDate(999, "Birthday", 3, 14, null, true, null))
        notFound(repo.editDetail(999, "tea", notes))
        notFound(repo.addDetail(sam, 999, "tea"))
        val detail = ok(repo.addDetail(sam, notes, "tea"))
        notFound(repo.editDetail(detail, "coffee", 999))
        notFound(repo.renameCategory(999, "Food"))
        notFound(repo.deleteCategory(999))
        assertEquals("tea", mem().categories.flatMap { it.details }.single().text)
    }

    @Test fun datesSortedByNextNullsLast() = runTest {
        ok(repo.addDate(sam, "Past", 1, 1, 2020, false, null))
        ok(repo.addDate(sam, "Later", 6, 1, null, true, null))
        ok(repo.addDate(sam, "Soon", 12, 20, null, true, 3))
        assertEquals(listOf("Soon", "Later", "Past"), mem().dates.map { it.date.label })
        assertNull(mem().dates.last().next)
        assertEquals(16, mem().dates.first().daysUntil)
    }

    @Test fun turnsComputedWhenYearKnown() = runTest {
        ok(repo.addDate(sam, "Birthday", 3, 14, 1990, true, 3))
        val v = mem().dates.single()
        assertEquals(LocalDate(2027, 3, 14), v.next)
        assertEquals(37, v.turns)
    }

    @Test fun giftStatusStampsToday() = runTest {
        val id = ok(repo.addGift(sam, "Book", " Birthday "))
        ok(repo.setGiftStatus(id, GiftStatus.BOUGHT))
        var g = mem().openGifts.single()
        assertEquals(LocalDate(2026, 12, 4), g.boughtOn)
        assertNull(g.givenOn)
        assertEquals("Birthday", g.occasion)
        ok(repo.setGiftStatus(id, GiftStatus.GIVEN))
        g = mem().giftHistory.single()
        assertEquals(LocalDate(2026, 12, 4), g.givenOn)
        assertTrue(mem().openGifts.isEmpty())
        ok(repo.setGiftStatus(id, GiftStatus.IDEA))
        g = mem().openGifts.single()
        assertNull(g.boughtOn)
        assertNull(g.givenOn)
    }

    @Test fun setGiftDateCanClearToUnknown() = runTest {
        val id = ok(repo.addGift(sam, "Book", null))
        ok(repo.setGiftStatus(id, GiftStatus.GIVEN))
        ok(repo.setGiftDate(id, LocalDate(2026, 11, 1), null))
        val g = mem().giftHistory.single()
        assertEquals(LocalDate(2026, 11, 1), g.boughtOn)
        assertNull(g.givenOn)
    }

    @Test fun historyOrderedNewestGivenFirstNullsLast() = runTest {
        suspend fun given(text: String, on: LocalDate?): Long {
            val id = ok(repo.addGift(sam, text, null))
            ok(repo.setGiftStatus(id, GiftStatus.GIVEN))
            ok(repo.setGiftDate(id, null, on))
            return id
        }
        given("unknown", null)
        given("old", LocalDate(2024, 1, 1))
        given("new", LocalDate(2025, 1, 1))
        assertEquals(listOf("new", "old", "unknown"), mem().giftHistory.map { it.text })
    }

    @Test fun updateGiftWritesEverythingOrNothing() = runTest {
        val id = ok(repo.addGift(sam, "Book", null))
        ok(repo.updateGift(id, " Novel ", "Birthday", GiftStatus.GIVEN, LocalDate(2026, 11, 1), LocalDate(2026, 11, 20)))
        val given = mem().giftHistory.single()
        assertEquals("Novel", given.text)
        assertEquals("Birthday", given.occasion)
        assertEquals(LocalDate(2026, 11, 1), given.boughtOn)
        assertEquals(LocalDate(2026, 11, 20), given.givenOn)
        // A refused edit (blank text, or dates that do not fit) changes nothing at all.
        assertInvalid(repo.updateGift(id, " ", null, GiftStatus.IDEA, null, null), InputProblem.GIFT_BLANK)
        assertInvalid(repo.updateGift(id, "Comic", null, GiftStatus.BOUGHT, LocalDate(2026, 11, 1), LocalDate(2026, 11, 2)), InputProblem.GIFT_BOUGHT_HAS_GIVEN)
        assertEquals(given, mem().giftHistory.single())
    }

    @Test fun giftDatesMustFitTheStatus() = runTest {
        val id = ok(repo.addGift(sam, "Book", null))
        assertInvalid(repo.setGiftDate(id, LocalDate(2026, 11, 1), null), InputProblem.GIFT_IDEA_HAS_DATES) // an idea has no dates
        ok(repo.setGiftStatus(id, GiftStatus.BOUGHT))
        assertInvalid(repo.setGiftDate(id, LocalDate(2026, 11, 1), LocalDate(2026, 11, 2)), InputProblem.GIFT_BOUGHT_HAS_GIVEN)
        ok(repo.setGiftStatus(id, GiftStatus.GIVEN))
        assertInvalid(repo.setGiftDate(id, LocalDate(2026, 11, 5), LocalDate(2026, 11, 1)), InputProblem.GIFT_GIVEN_BEFORE_BOUGHT) // given before bought
        ok(repo.setGiftDate(id, LocalDate(2026, 11, 1), LocalDate(2026, 11, 5)))
    }

    @Test fun addingForAMissingPersonIsNotFound() = runTest {
        val likes = repo.categories().first().first { it.builtinKey == "likes" }.id
        for (result in listOf(
            repo.addDetail(999, likes, "tea"),
            repo.addDate(999, "Birthday", 3, 9, null, true, 7),
            repo.addGift(999, "Book", null),
        )) {
            assertIs<AppError.DatabaseError.NotFound>(assertIs<DataResult.Error>(result).throwable)
        }
    }

    @Test fun openGiftsNewestFirst() = runTest {
        ok(repo.addGift(sam, "a", null))
        val b = ok(repo.addGift(sam, "b", null))
        ok(repo.setGiftStatus(b, GiftStatus.BOUGHT))
        assertEquals(listOf("b", "a"), mem().openGifts.map { it.text })
    }

    @Test fun givenBeforeReturnsUpToThree() = runTest {
        for ((i, t) in listOf("a", "b", "c", "d").withIndex()) {
            val id = ok(repo.addGift(sam, t, null))
            ok(repo.setGiftStatus(id, GiftStatus.GIVEN))
            ok(repo.setGiftDate(id, null, LocalDate(2025, 1, 1 + i)))
        }
        ok(repo.addGift(sam, "idea", null))
        assertEquals(listOf("d", "c", "b"), ok(repo.givenBefore(sam)))
    }

    @Test fun existingTextsAreLowercasedTrimmed() = runTest {
        ok(repo.addDetail(sam, notes, "  Likes TEA "))
        ok(repo.addGift(sam, "Book", null))
        assertEquals(setOf("likes tea", "book"), ok(repo.existingTexts(sam)))
    }
}

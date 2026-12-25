package com.lattice.core.data.repository

import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.dao.DetailRow
import com.lattice.core.data.db.entities.DetailCategoryEntity
import com.lattice.core.data.db.entities.GiftEntity
import com.lattice.core.data.db.entities.PersonDateEntity
import com.lattice.core.data.db.entities.PersonDetailEntity
import com.lattice.core.data.model.CategoryDetails
import com.lattice.core.data.model.Detail
import com.lattice.core.data.model.DetailCategory
import com.lattice.core.data.model.Gift
import com.lattice.core.data.model.PersonDate
import com.lattice.core.data.model.PersonDateView
import com.lattice.core.data.model.PersonMemory
import com.lattice.core.data.reminders.DateMath
import com.lattice.core.data.time.AppClock
import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.InputProblem
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/**
 * What the user remembers about a person: facts under categories, dates and gifts. Every write is
 * one transaction; bad input is an [AppError.ValidationError.Refused] carrying an [InputProblem]
 * code, which core/ui words (`InputProblem.text()`). Text is stored trimmed.
 */
@MustUseReturnValues
class PersonMemoryRepository(
    private val db: LatticeDatabase,
    private val clock: AppClock,
) {
    private val dao = db.memoryDao()

    // --- Reading ---

    fun memory(personId: Long): Flow<PersonMemory> =
        combine(dao.categories(), dao.details(personId), dao.dates(personId), dao.gifts(personId)) { cats, details, dates, gifts ->
            val today = clock.today()
            val byCategory = details.map { it.toModel() }.groupBy { it.categoryId }
            val views = dates.map { it.toModel().view(today) }.sortedWith(
                compareBy<PersonDateView> { it.next == null }
                    .thenBy { it.next }
                    .thenBy { it.date.month }
                    .thenBy { it.date.day }
                    .thenBy { it.date.id },
            )
            val models = gifts.map { it.toModel() }
            PersonMemory(
                dates = views,
                categories = cats.filter { !it.hidden }
                    .map { CategoryDetails(it.toModel(), byCategory[it.id].orEmpty()) },
                openGifts = models.filter { it.status != GiftStatus.GIVEN }.sortedByDescending { it.id },
                giftHistory = models.filter { it.status == GiftStatus.GIVEN }.sortedWith(
                    compareBy<Gift> { it.givenOn == null }
                        .thenByDescending { it.givenOn }
                        .thenByDescending { it.id },
                ),
            )
        }

    /** Every category, hidden included, in order. */
    fun categories(): Flow<List<DetailCategory>> = dao.categories().map { rows -> rows.map { it.toModel() } }

    suspend fun detailCount(categoryId: Long): DataResult<Int> = dataCall { dao.detailCount(categoryId) }

    /** The texts of up to the 3 most recent given gifts, for the hint. */
    suspend fun givenBefore(personId: Long): DataResult<List<String>> = dataCall { dao.recentGivenTexts(personId) }

    /** Lowercased, trimmed texts of the person's details and gifts, for suggestion de-duplication. */
    suspend fun existingTexts(personId: Long): DataResult<Set<String>> = dataCall {
        (dao.detailTexts(personId) + dao.giftTexts(personId)).mapTo(HashSet()) { it.trim().lowercase() }
    }

    // --- Categories ---

    suspend fun addCategory(name: String): DataResult<Long> = dataCall {
        val n = required(name, InputProblem.CATEGORY_NAME_BLANK)
        db.writeTransaction {
            requireNameFree(n, exceptId = null)
            dao.insertCategory(DetailCategoryEntity(name = n, sortOrder = (dao.maxCategorySort() ?: -1) + 1))
        }
    }

    suspend fun renameCategory(id: Long, name: String): DataResult<Unit> = dataCall {
        val n = required(name, InputProblem.CATEGORY_NAME_BLANK)
        db.writeTransaction {
            val category = dao.getCategory(id) ?: throw AppError.DatabaseError.NotFound()
            requireNameFree(n, exceptId = id)
            dao.updateCategory(category.copy(name = n))
        }
    }

    suspend fun setCategoryHidden(id: Long, hidden: Boolean): DataResult<Unit> = dataCall {
        db.writeTransaction {
            val category = dao.getCategory(id) ?: throw AppError.DatabaseError.NotFound()
            dao.updateCategory(category.copy(hidden = hidden))
        }
    }

    /** Moves the category to [toIndex] (clamped) and renumbers every category's order. */
    suspend fun moveCategory(id: Long, toIndex: Int): DataResult<Unit> = dataCall {
        db.writeTransaction {
            val all = dao.categoriesNow().toMutableList()
            val from = all.indexOfFirst { it.id == id }
            if (from < 0) throw AppError.DatabaseError.NotFound()
            val moved = all.removeAt(from)
            all.add(toIndex.coerceIn(0, all.size), moved)
            all.forEachIndexed { index, c -> if (c.sortOrder != index) dao.setCategorySort(c.id, index) }
        }
    }

    /** Built-in categories cannot be deleted. A custom one takes its details with it. */
    suspend fun deleteCategory(id: Long): DataResult<Unit> = dataCall {
        db.writeTransaction {
            val category = dao.getCategory(id) ?: throw AppError.DatabaseError.NotFound()
            if (category.builtinKey != null) throw invalid(InputProblem.CATEGORY_BUILTIN)
            dao.deleteCategory(id)
        }
    }

    private suspend fun requireNameFree(name: String, exceptId: Long?) {
        val taken = dao.categoriesNow().any { it.id != exceptId && it.name.trim().equals(name, ignoreCase = true) }
        if (taken) throw invalid(InputProblem.CATEGORY_TAKEN)
    }

    // --- Details ---

    suspend fun addDetail(
        personId: Long,
        categoryId: Long,
        text: String,
        sourceEntryId: Long? = null,
    ): DataResult<Long> = dataCall {
        val t = required(text, InputProblem.DETAIL_BLANK)
        val now = clock.now().toEpochMilliseconds()
        db.writeTransaction {
            requirePerson(personId)
            dao.getCategory(categoryId) ?: throw AppError.DatabaseError.NotFound()
            dao.insertDetail(
                PersonDetailEntity(personId = personId, categoryId = categoryId, text = t, sourceEntryId = sourceEntryId, createdAt = now, updatedAt = now),
            )
        }
    }

    suspend fun editDetail(id: Long, text: String, categoryId: Long): DataResult<Unit> = dataCall {
        val t = required(text, InputProblem.DETAIL_BLANK)
        db.writeTransaction {
            val detail = dao.getDetail(id) ?: throw AppError.DatabaseError.NotFound()
            dao.getCategory(categoryId) ?: throw AppError.DatabaseError.NotFound()
            dao.updateDetail(detail.copy(text = t, categoryId = categoryId, updatedAt = clock.now().toEpochMilliseconds()))
        }
    }

    suspend fun deleteDetail(id: Long): DataResult<Unit> = dataCall {
        db.writeTransaction { dao.deleteDetail(id) }
    }

    // --- Dates ---

    suspend fun addDate(
        personId: Long,
        label: String,
        month: Int,
        day: Int,
        year: Int?,
        repeatsYearly: Boolean,
        headsUpDays: Int?,
    ): DataResult<Long> = dataCall {
        val l = required(label, InputProblem.DATE_LABEL_BLANK)
        checkDate(month, day, year, repeatsYearly, headsUpDays)
        val now = clock.now().toEpochMilliseconds()
        db.writeTransaction {
            requirePerson(personId)
            dao.insertDate(
                PersonDateEntity(
                    personId = personId,
                    label = l,
                    month = month,
                    day = day,
                    year = year,
                    repeatsYearly = repeatsYearly,
                    headsUpDays = headsUpDays,
                    createdAt = now,
                ),
            )
        }
    }

    suspend fun editDate(
        id: Long,
        label: String,
        month: Int,
        day: Int,
        year: Int?,
        repeatsYearly: Boolean,
        headsUpDays: Int?,
    ): DataResult<Unit> = dataCall {
        val l = required(label, InputProblem.DATE_LABEL_BLANK)
        checkDate(month, day, year, repeatsYearly, headsUpDays)
        db.writeTransaction {
            val date = dao.getDate(id) ?: throw AppError.DatabaseError.NotFound()
            dao.updateDate(date.copy(label = l, month = month, day = day, year = year, repeatsYearly = repeatsYearly, headsUpDays = headsUpDays))
        }
    }

    suspend fun deleteDate(id: Long): DataResult<Unit> = dataCall {
        db.writeTransaction { dao.deleteDate(id) }
    }

    private fun checkDate(month: Int, day: Int, year: Int?, repeatsYearly: Boolean, headsUpDays: Int?) {
        DateMath.dateProblem(month, day, year, repeatsYearly, headsUpDays)?.let { throw invalid(it) }
    }

    // --- Gifts ---

    suspend fun addGift(personId: Long, text: String, occasion: String?): DataResult<Long> = dataCall {
        val t = required(text, InputProblem.GIFT_BLANK)
        val now = clock.now().toEpochMilliseconds()
        db.writeTransaction {
            requirePerson(personId)
            dao.insertGift(GiftEntity(personId = personId, text = t, occasion = occasion.cleaned(), status = GiftStatus.IDEA, createdAt = now, updatedAt = now))
        }
    }

    suspend fun editGift(id: Long, text: String, occasion: String?): DataResult<Unit> = dataCall {
        val t = required(text, InputProblem.GIFT_BLANK)
        db.writeTransaction {
            val gift = dao.getGift(id) ?: throw AppError.DatabaseError.NotFound()
            dao.updateGift(gift.copy(text = t, occasion = occasion.cleaned(), updatedAt = clock.now().toEpochMilliseconds()))
        }
    }

    /**
     * Idea clears both dates. Bought sets `boughtOn` (kept if already set, else today) and clears
     * `givenOn`. Given sets `givenOn` (kept if already set, else today) and keeps `boughtOn`.
     */
    suspend fun setGiftStatus(id: Long, status: GiftStatus): DataResult<Unit> = dataCall {
        val today = clock.today().toString()
        db.writeTransaction {
            val gift = dao.getGift(id) ?: throw AppError.DatabaseError.NotFound()
            val updated = when (status) {
                GiftStatus.IDEA -> gift.copy(boughtOn = null, givenOn = null)
                GiftStatus.BOUGHT -> gift.copy(boughtOn = gift.boughtOn ?: today, givenOn = null)
                GiftStatus.GIVEN -> gift.copy(givenOn = gift.givenOn ?: today)
            }
            dao.updateGift(updated.copy(status = status, updatedAt = clock.now().toEpochMilliseconds()))
        }
    }

    /**
     * Sets both dates as given; null clears one ("unknown"). The status is unchanged, and the dates
     * must fit it (see [giftDateProblem]).
     */
    suspend fun setGiftDate(id: Long, boughtOn: LocalDate?, givenOn: LocalDate?): DataResult<Unit> = dataCall {
        db.writeTransaction {
            val gift = dao.getGift(id) ?: throw AppError.DatabaseError.NotFound()
            giftDateProblem(gift.status, boughtOn, givenOn)?.let { throw invalid(it) }
            dao.updateGift(gift.copy(boughtOn = boughtOn?.toString(), givenOn = givenOn?.toString(), updatedAt = clock.now().toEpochMilliseconds()))
        }
    }

    /**
     * The gift dialog's edit: text, occasion, status and both dates exactly as given, in one write,
     * so a failure changes nothing. The dates must fit the status (see [giftDateProblem]).
     */
    suspend fun updateGift(
        id: Long,
        text: String,
        occasion: String?,
        status: GiftStatus,
        boughtOn: LocalDate?,
        givenOn: LocalDate?,
    ): DataResult<Unit> = dataCall {
        val t = required(text, InputProblem.GIFT_BLANK)
        giftDateProblem(status, boughtOn, givenOn)?.let { throw invalid(it) }
        db.writeTransaction {
            val gift = dao.getGift(id) ?: throw AppError.DatabaseError.NotFound()
            dao.updateGift(
                gift.copy(
                    text = t,
                    occasion = occasion.cleaned(),
                    status = status,
                    boughtOn = boughtOn?.toString(),
                    givenOn = givenOn?.toString(),
                    updatedAt = clock.now().toEpochMilliseconds(),
                ),
            )
        }
    }

    /**
     * Why dates do not fit [status], or null: an idea has no dates, a bought gift has no given date,
     * and a gift is not given before it was bought. A null date is "unknown" and always fits.
     */
    private fun giftDateProblem(status: GiftStatus, boughtOn: LocalDate?, givenOn: LocalDate?): InputProblem? = when {
        status == GiftStatus.IDEA && (boughtOn != null || givenOn != null) -> InputProblem.GIFT_IDEA_HAS_DATES
        status == GiftStatus.BOUGHT && givenOn != null -> InputProblem.GIFT_BOUGHT_HAS_GIVEN
        boughtOn != null && givenOn != null && givenOn < boughtOn -> InputProblem.GIFT_GIVEN_BEFORE_BOUGHT
        else -> null
    }

    suspend fun deleteGift(id: Long): DataResult<Unit> = dataCall {
        db.writeTransaction { dao.deleteGift(id) }
    }

    // --- Helpers ---

    private fun invalid(problem: InputProblem) = AppError.ValidationError.Refused(problem)

    /** A missing person is [AppError.DatabaseError.NotFound], not a foreign-key failure on insert. */
    private suspend fun requirePerson(personId: Long) {
        if (dao.personExists(personId) == 0) throw AppError.DatabaseError.NotFound()
    }

    private fun required(value: String, problem: InputProblem): String =
        value.trim().ifEmpty { throw invalid(problem) }

    private fun String?.cleaned(): String? = this?.trim()?.ifEmpty { null }

    private fun DetailCategoryEntity.toModel() = DetailCategory(id, name, builtinKey, sortOrder, hidden)

    private fun DetailRow.toModel() = Detail(
        id,
        personId,
        categoryId,
        text,
        sourceEntryId,
        sourceDate?.let(LocalDate::parse),
        Instant.fromEpochMilliseconds(createdAt),
        Instant.fromEpochMilliseconds(updatedAt),
    )

    private fun PersonDateEntity.toModel() = PersonDate(id, personId, label, month, day, year, repeatsYearly, headsUpDays)

    private fun PersonDate.view(today: LocalDate): PersonDateView {
        val next = DateMath.nextOccurrence(month, day, year, repeatsYearly, today)
        val turns = if (next != null && year != null && repeatsYearly) (next.year - year).takeIf { it > 0 } else null
        return PersonDateView(this, next, next?.let { today.daysUntil(it) }, turns)
    }

    private fun GiftEntity.toModel() = Gift(
        id,
        personId,
        text,
        occasion,
        status,
        boughtOn?.let(LocalDate::parse),
        givenOn?.let(LocalDate::parse),
    )
}

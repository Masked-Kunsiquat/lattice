package com.lattice.core.data.model

import com.lattice.core.data.db.GiftStatus
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

data class DetailCategory(
    val id: Long,
    val name: String,
    val builtinKey: String?,
    val sortOrder: Int,
    val hidden: Boolean,
)

/** [sourceDate] is the source entry's local date; null when there is no source entry. */
data class Detail(
    val id: Long,
    val personId: Long,
    val categoryId: Long,
    val text: String,
    val sourceEntryId: Long?,
    val sourceDate: LocalDate?,
    val createdAt: Instant,
    val updatedAt: Instant,
)

/** A category with its details, newest first. */
data class CategoryDetails(val category: DetailCategory, val details: List<Detail>)

data class PersonDate(
    val id: Long,
    val personId: Long,
    val label: String,
    val month: Int,
    val day: Int,
    val year: Int?,
    val repeatsYearly: Boolean,
    val headsUpDays: Int?,
)

/** [next] is null for a once-date in the past; [turns] is null without a year. */
data class PersonDateView(
    val date: PersonDate,
    val next: LocalDate?,
    val daysUntil: Int?,
    val turns: Int?,
)

data class Gift(
    val id: Long,
    val personId: Long,
    val text: String,
    val occasion: String?,
    val status: GiftStatus,
    val boughtOn: LocalDate?,
    val givenOn: LocalDate?,
)

/** Dates by `next` (nulls last); visible categories in order; open gifts newest first; history newest given first. */
data class PersonMemory(
    val dates: List<PersonDateView>,
    val categories: List<CategoryDetails>,
    val openGifts: List<Gift>,
    val giftHistory: List<Gift>,
)

data class RelationshipLabel(
    val id: Long,
    val name: String,
    val builtinKey: String?,
    val sortOrder: Int,
)

/** [otherIs] is what the other person is to this person; [personIs] is what this person is to them. */
data class PersonLinkView(
    val linkId: Long,
    val otherId: Long,
    val otherName: String,
    val otherIs: String,
    val personIs: String,
)

/** [labels] are the person's own labels, in label order; every label comes from `labels()`. */
data class Relationships(
    val labels: List<RelationshipLabel>,
    val links: List<PersonLinkView>,
)

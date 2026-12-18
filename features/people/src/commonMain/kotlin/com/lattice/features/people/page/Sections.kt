package com.lattice.features.people.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.model.CategoryDetails
import com.lattice.core.data.model.Detail
import com.lattice.core.data.model.Gift
import com.lattice.core.data.model.PersonDate
import com.lattice.core.data.model.PersonDateView
import com.lattice.core.data.model.PersonLinkView
import com.lattice.core.data.model.PersonPage
import com.lattice.core.data.model.RelationshipLabel
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.StayInTouchView
import com.lattice.core.ui.components.AddButton
import com.lattice.core.ui.components.emoji
import com.lattice.features.people.formatDate
import com.lattice.features.people.formatDateRow
import com.lattice.features.people.formatGiftRow
import com.lattice.features.people.formatShortDate
import com.lattice.features.people.formatStayInTouch
import kotlinx.datetime.LocalDate
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.detail_from_entry
import com.lattice.features.people.resources.gift_mark_bought
import com.lattice.features.people.resources.gift_mark_given
import com.lattice.features.people.resources.handles_also
import com.lattice.features.people.resources.manage_categories
import com.lattice.features.people.resources.person_archived
import com.lattice.features.people.resources.person_last_with
import com.lattice.features.people.resources.person_no_check_ins
import com.lattice.features.people.resources.relationships
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.people.resources.section_add
import com.lattice.features.people.resources.section_dates
import com.lattice.features.people.resources.section_gifts
import com.lattice.features.people.resources.section_add_date
import com.lattice.features.people.resources.section_add_gift
import com.lattice.features.people.resources.section_add_label
import com.lattice.features.people.resources.section_add_link
import com.lattice.features.people.resources.section_add_to
import com.lattice.features.people.resources.edit
import com.lattice.features.people.resources.unlink

// Each section's first row (its header, or its lone "+ Add …" row when empty) carries the tag
// "section-…", so tests can check the order of sections.

internal fun LazyListScope.datesSection(
    dates: List<PersonDateView>,
    onAdd: () -> Unit,
    onEdit: (PersonDate) -> Unit,
) {
    if (dates.isEmpty()) {
        item(key = "dates-add") { AddRow(stringResource(Res.string.section_add_date), "section-dates", onAdd) }
        return
    }
    item(key = "dates-header") { SectionHeader(stringResource(Res.string.section_dates), "section-dates", "add-dates", onAdd) }
    items(dates, key = { "date-${it.date.id}" }) { view ->
        Text(
            formatDateRow(view),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().testTag("date-${view.date.id}")
                .clickable { onEdit(view.date) }.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

internal fun LazyListScope.categorySection(
    group: CategoryDetails,
    onAdd: () -> Unit,
    onEdit: (Detail) -> Unit,
    onOpenEntry: (Long) -> Unit,
    today: LocalDate,
) {
    val id = group.category.id
    if (group.details.isEmpty()) {
        item(key = "category-$id-add") { AddRow(stringResource(Res.string.section_add_to, group.category.name), "section-category-$id", onAdd) }
        return
    }
    item(key = "category-$id-header") { SectionHeader(group.category.name, "section-category-$id", "add-category-$id", onAdd) }
    items(group.details, key = { "detail-${it.id}" }) { detail -> DetailRow(detail, today, { onEdit(detail) }, onOpenEntry) }
}

@Composable
private fun DetailRow(detail: Detail, today: LocalDate, onEdit: () -> Unit, onOpenEntry: (Long) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag("detail-${detail.id}").clickable(onClick = onEdit)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(detail.text, style = MaterialTheme.typography.bodyLarge)
        val entryId = detail.sourceEntryId
        if (entryId != null) {
            val date = detail.sourceDate?.let { " · ${formatShortDate(it, today)}" }.orEmpty()
            Text(
                stringResource(Res.string.detail_from_entry, date),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("detail-source-${detail.id}").clickable { onOpenEntry(entryId) }
                    .padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
            )
        }
    }
}

internal fun LazyListScope.giftsSection(
    open: List<Gift>,
    history: List<Gift>,
    onAdd: () -> Unit,
    onEdit: (Gift) -> Unit,
    onStep: (Long, GiftStatus) -> Unit,
) {
    if (open.isEmpty() && history.isEmpty()) {
        item(key = "gifts-add") { AddRow(stringResource(Res.string.section_add_gift), "section-gifts", onAdd) }
        return
    }
    item(key = "gifts-header") { SectionHeader(stringResource(Res.string.section_gifts), "section-gifts", "add-gifts", onAdd) }
    items(open + history, key = { "gift-${it.id}" }) { gift -> GiftRow(gift, { onEdit(gift) }, onStep) }
}

@Composable
private fun GiftRow(gift: Gift, onEdit: () -> Unit, onStep: (Long, GiftStatus) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            formatGiftRow(gift),
            style = MaterialTheme.typography.bodyLarge,
            color = if (gift.status == GiftStatus.GIVEN) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).testTag("gift-${gift.id}").clickable(onClick = onEdit)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
        val next = when (gift.status) {
            GiftStatus.IDEA -> GiftStatus.BOUGHT
            GiftStatus.BOUGHT -> GiftStatus.GIVEN
            GiftStatus.GIVEN -> null
        }
        if (next != null) {
            TextButton(onClick = { onStep(gift.id, next) }, modifier = Modifier.testTag("gift-step-${gift.id}")) {
                Text(if (next == GiftStatus.BOUGHT) stringResource(Res.string.gift_mark_bought) else stringResource(Res.string.gift_mark_given))
            }
        }
    }
}

/**
 * The person's labels, their links ("Jo (mom) ›", which opens Jo, with Edit and Unlink), then
 * "+ Add label" and "+ Add link".
 */
internal fun LazyListScope.relationshipsSection(
    labels: List<RelationshipLabel>,
    links: List<PersonLinkView>,
    onAddLabel: () -> Unit,
    onAddLink: () -> Unit,
    onEditLink: (PersonLinkView) -> Unit,
    onUnlink: (PersonLinkView) -> Unit,
    onOpenPerson: (Long) -> Unit,
) {
    item(key = "relationships-header") {
        Text(
            stringResource(Res.string.relationships),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.fillMaxWidth().testTag("section-relationships").padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    if (labels.isNotEmpty()) {
        item(key = "relationships-labels") {
            Text(
                labels.joinToString(" · ") { it.name },
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth().testTag("relationship-labels").padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
    items(links, key = { "link-${it.linkId}" }) { link ->
        Row(modifier = Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                linkText(link),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f).testTag("link-${link.linkId}").clickable { onOpenPerson(link.otherId) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
            TextButton(onClick = { onEditLink(link) }, modifier = Modifier.testTag("link-edit-${link.linkId}")) { Text(stringResource(Res.string.edit)) }
            TextButton(onClick = { onUnlink(link) }, modifier = Modifier.testTag("link-unlink-${link.linkId}")) { Text(stringResource(Res.string.unlink)) }
        }
    }
    item(key = "relationships-add") {
        Row(modifier = Modifier.padding(horizontal = 4.dp)) {
            AddButton(stringResource(Res.string.section_add_label), onClick = onAddLabel, modifier = Modifier.testTag("add-label"))
            AddButton(stringResource(Res.string.section_add_link), onClick = onAddLink, modifier = Modifier.testTag("add-link"))
        }
    }
}

/** "Jo (mom) ›". */
internal fun linkText(link: PersonLinkView) = "${link.otherName} (${link.otherIs}) ›"

/** The stay-in-touch line; tapping it opens its dialog. */
internal fun LazyListScope.stayInTouchSection(view: StayInTouchView?, onEdit: () -> Unit) {
    item(key = "stay-in-touch") {
        Text(
            formatStayInTouch(view),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().testTag("section-stay-in-touch").clickable(onClick = onEdit)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/** After the categories: opens the categories screen. */
internal fun LazyListScope.manageCategoriesRow(onManage: () -> Unit) {
    item(key = "manage-categories") {
        TextButton(onClick = onManage, modifier = Modifier.testTag("manage-categories").padding(horizontal = 4.dp)) {
            Text(stringResource(Res.string.manage_categories))
        }
    }
}

@Composable
private fun SectionHeader(title: String, tag: String, addTag: String, onAdd: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().testTag(tag).padding(start = 16.dp, end = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        AddButton(stringResource(Res.string.section_add), onClick = onAdd, modifier = Modifier.testTag(addTag))
    }
}

@Composable
private fun AddRow(text: String, tag: String, onAdd: () -> Unit) {
    AddButton(text, onClick = onAdd, modifier = Modifier.testTag(tag).padding(horizontal = 4.dp))
}

/** Name, handles, the person's labels and links ("Jo (mom) ›"), last with, archived. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Header(
    page: PersonPage,
    labels: List<RelationshipLabel>,
    links: List<PersonLinkView>,
    onOpenPerson: (Long) -> Unit,
) {
    val primary = page.handles.firstOrNull()
    val aliases = page.handles.filter { !it.isPrimary }
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(page.person.displayName, style = MaterialTheme.typography.headlineSmall)
        primary?.let { Text("@${it.handle}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
        if (aliases.isNotEmpty()) {
            Text(
                stringResource(Res.string.handles_also, aliases.joinToString(", ") { "@${it.handle}" }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (labels.isNotEmpty()) {
            Text(
                labels.joinToString(" · ") { it.name },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("header-labels"),
            )
        }
        if (links.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                links.forEach { link ->
                    Text(
                        linkText(link),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("header-link-${link.linkId}").clickable { onOpenPerson(link.otherId) },
                    )
                }
            }
        }
        Text(
            page.lastWith?.let { stringResource(Res.string.person_last_with, formatDate(it)) } ?: stringResource(Res.string.person_no_check_ins),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (page.person.archived) {
            Text(stringResource(Res.string.person_archived), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TimelineRow(item: TimelineItem, onClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(formatDate(item.localDate), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            item.mood?.let { Text(Face.nearest(it.valence).emoji()) }
        }
        if (item.text.isNotBlank()) Text(item.text, style = MaterialTheme.typography.bodyLarge, maxLines = 3)
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
    }
}

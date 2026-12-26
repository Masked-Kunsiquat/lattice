package com.lattice.features.people.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.lattice.core.data.model.CategoryDetails
import com.lattice.core.data.model.Detail
import com.lattice.core.data.model.PersonDate
import com.lattice.core.data.model.PersonDateView
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.text.formatShortDate
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.formatDateRow
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.about_add_date
import com.lattice.features.people.resources.about_add_gift
import com.lattice.features.people.resources.about_empty
import com.lattice.features.people.resources.about_title
import com.lattice.features.people.resources.detail_from_entry
import com.lattice.features.people.resources.detail_from_entry_state
import com.lattice.features.people.resources.manage_categories
import com.lattice.features.people.resources.section_add_to
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/** The built-in categories shown as chips; every other category (Notes, custom ones) shows lines. */
private val CHIP_CATEGORIES = setOf("likes", "dislikes")

/**
 * The About card (#129): the person's dates first, then each category that has details under an
 * uppercase heading (Likes and Dislikes as chips, the rest as lines). Its "+" opens a menu: Date,
 * each visible category, Gift idea and Manage categories. With nothing noted it is one line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AboutCard(
    dates: List<PersonDateView>,
    categories: List<CategoryDetails>,
    today: LocalDate,
    onAddDate: () -> Unit,
    onAddDetail: (categoryId: Long) -> Unit,
    onAddGift: () -> Unit,
    onManageCategories: () -> Unit,
    onEditDate: (PersonDate) -> Unit,
    onEditDetail: (Detail) -> Unit,
    onOpenEntry: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(Res.string.about_title)
    SectionCard(
        title = title,
        modifier = modifier.testTag("section-about"),
        onAdd = { menuOpen = true },
        addDescription = stringResource(Res.string.section_add_to, title),
        addModifier = Modifier.testTag("about-add"),
        addMenu = {
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                MenuItem(stringResource(Res.string.about_add_date), "about-add-date") {
                    menuOpen = false
                    onAddDate()
                }
                categories.forEach { group ->
                    MenuItem(group.category.name, "about-add-category-${group.category.id}") {
                        menuOpen = false
                        onAddDetail(group.category.id)
                    }
                }
                MenuItem(stringResource(Res.string.about_add_gift), "about-add-gift") {
                    menuOpen = false
                    onAddGift()
                }
                MenuItem(stringResource(Res.string.manage_categories), "about-manage-categories") {
                    menuOpen = false
                    onManageCategories()
                }
            }
        },
    ) {
        val noted = categories.filter { it.details.isNotEmpty() }
        val fromEntry = stringResource(Res.string.detail_from_entry_state)
        if (dates.isEmpty() && noted.isEmpty()) {
            Text(
                stringResource(Res.string.about_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("about-empty"),
            )
        }
        dates.forEach { view ->
            Text(
                formatDateRow(view, today),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth().testTag("date-${view.date.id}")
                    .clickable { onEditDate(view.date) }.padding(vertical = Spacing.tight),
            )
        }
        noted.forEach { group ->
            Text(
                group.category.name.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Read as written: all capitals can be spelled out letter by letter.
                modifier = Modifier.padding(top = Spacing.tight).testTag("about-category-${group.category.id}").semantics {
                    heading()
                    contentDescription = group.category.name
                },
            )
            if (group.category.builtinKey in CHIP_CATEGORIES) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
                    group.details.forEach { detail ->
                        val sourced = detail.sourceEntryId != null
                        SuggestionChip(
                            onClick = { onEditDetail(detail) },
                            label = {
                                Text(detail.text)
                            },
                            // The mark is drawn, not read: the chip says where it came from instead.
                            icon = if (sourced) {
                                { Icon(LatticeIcons.FromElsewhere, contentDescription = null, modifier = Modifier.size(SuggestionChipDefaults.IconSize)) }
                            } else {
                                null
                            },
                            modifier = Modifier.testTag("detail-${detail.id}").semantics { if (sourced) stateDescription = fromEntry },
                        )
                    }
                }
            } else {
                group.details.forEach { detail -> DetailLine(detail, today, { onEditDetail(detail) }, onOpenEntry) }
            }
        }
    }
}

@Composable
private fun MenuItem(text: String, tag: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, onClick = onClick, modifier = Modifier.testTag(tag))
}

/** A detail as a line, with "from your entry · Dec 4 ›" under it when it was noted from an entry. */
@Composable
private fun DetailLine(detail: Detail, today: LocalDate, onEdit: () -> Unit, onOpenEntry: (Long) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag("detail-${detail.id}").clickable(onClick = onEdit).padding(vertical = Spacing.tight),
        verticalArrangement = Arrangement.spacedBy(Spacing.tight),
    ) {
        Text(detail.text, style = MaterialTheme.typography.bodyLarge)
        val entryId = detail.sourceEntryId
        if (entryId != null) {
            val date = detail.sourceDate?.let { " · ${formatShortDate(it, today)}" }.orEmpty()
            Text(
                stringResource(Res.string.detail_from_entry, date),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("detail-source-${detail.id}").clickable { onOpenEntry(entryId) }.padding(vertical = Spacing.tight),
            )
        }
    }
}

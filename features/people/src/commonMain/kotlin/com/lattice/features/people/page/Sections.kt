package com.lattice.features.people.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.lattice.core.data.model.Gift
import com.lattice.core.data.model.TimelineItem
import com.lattice.core.data.mood.Face
import com.lattice.core.data.repository.StayInTouchView
import com.lattice.core.ui.components.AddButton
import com.lattice.core.ui.components.emoji
import com.lattice.features.people.formatDate
import com.lattice.features.people.formatGiftRow
import com.lattice.features.people.formatStayInTouch
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.gift_mark_bought
import com.lattice.features.people.resources.gift_mark_given
import org.jetbrains.compose.resources.stringResource
import com.lattice.features.people.resources.section_add
import com.lattice.features.people.resources.section_gifts
import com.lattice.features.people.resources.section_add_gift

// Each section's first row (its header, or its lone "+ Add …" row when empty) carries the tag
// "section-…", so tests can check the order of sections.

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

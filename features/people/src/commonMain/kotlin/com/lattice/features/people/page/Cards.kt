package com.lattice.features.people.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.lattice.core.data.db.GiftStatus
import com.lattice.core.data.model.Gift
import com.lattice.core.data.repository.StayInTouchView
import com.lattice.core.ui.components.FoldedSection
import com.lattice.core.ui.components.SectionCard
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.formatGiftRow
import com.lattice.features.people.formatStayInTouch
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.gift_mark_bought
import com.lattice.features.people.resources.gift_mark_given
import com.lattice.features.people.resources.gifts_given
import com.lattice.features.people.resources.gifts_title
import com.lattice.features.people.resources.section_add_to
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource

/**
 * Gift ideas (#129), shown only when there are gifts: open ones as rows with their next step,
 * given ones folded under "Given · N". Its "+" adds an idea.
 */
@Composable
internal fun GiftsCard(
    open: List<Gift>,
    given: List<Gift>,
    today: LocalDate,
    onAdd: () -> Unit,
    onEdit: (Gift) -> Unit,
    onStep: (Long, GiftStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(Res.string.gifts_title)
    SectionCard(
        title = title,
        modifier = modifier.testTag("section-gifts"),
        onAdd = onAdd,
        addDescription = stringResource(Res.string.section_add_to, title),
    ) {
        open.forEach { gift -> GiftRow(gift, today, { onEdit(gift) }, onStep) }
        if (given.isNotEmpty()) {
            FoldedSection(stringResource(Res.string.gifts_given, given.size), modifier = Modifier.testTag("gifts-given")) {
                given.forEach { gift -> GiftRow(gift, today, { onEdit(gift) }, onStep) }
            }
        }
    }
}

/** A gift: its line (a tap edits it) and, until it is given, its next step ("Mark bought"). */
@Composable
private fun GiftRow(gift: Gift, today: LocalDate, onEdit: () -> Unit, onStep: (Long, GiftStatus) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            formatGiftRow(gift, today),
            style = MaterialTheme.typography.bodyLarge,
            color = if (gift.status == GiftStatus.GIVEN) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).testTag("gift-${gift.id}").clickable(onClick = onEdit).padding(vertical = Spacing.item),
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

/** "Stay in touch: every 3 weeks · next by Dec 19", shown only when it is on; a tap opens its dialog. */
@Composable
internal fun StayInTouchCard(view: StayInTouchView, today: LocalDate, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    SectionCard(
        title = null,
        modifier = modifier.testTag("section-stay-in-touch"),
        onClick = onEdit,
    ) {
        Text(formatStayInTouch(today, view), style = MaterialTheme.typography.bodyMedium)
    }
}

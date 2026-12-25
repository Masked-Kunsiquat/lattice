package com.lattice.features.people.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import com.lattice.core.data.insights.MIN_DAYS
import com.lattice.core.data.insights.PersonLine
import com.lattice.core.data.model.PersonPage
import com.lattice.core.ui.components.StatTile
import com.lattice.core.ui.text.signedFigures
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.Spacing
import com.lattice.features.people.formatLastWith
import com.lattice.features.people.resources.Res
import com.lattice.features.people.resources.mood_sheet_close
import com.lattice.features.people.resources.mood_sheet_title
import com.lattice.features.people.resources.person_mood_better
import com.lattice.features.people.resources.person_mood_days
import com.lattice.features.people.resources.person_mood_thin
import com.lattice.features.people.resources.person_mood_unclear
import com.lattice.features.people.resources.person_mood_worse
import com.lattice.features.people.resources.person_with_empty
import com.lattice.features.people.resources.tile_days_with
import com.lattice.features.people.resources.tile_empty
import com.lattice.features.people.resources.tile_last_with
import com.lattice.features.people.resources.tile_mood
import com.lattice.features.people.resources.tile_mood_needed
import com.lattice.features.people.resources.tile_mood_no_days
import com.lattice.features.people.resources.tile_mood_unclear
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The number of distinct days they were marked "with" (all time, from the With them history). */
internal fun daysWith(page: PersonPage): Int = page.withHistory.mapTo(HashSet()) { it.localDate }.size

/**
 * Three numbers at a glance (#129): "Last with", "Days with" and the mood of those days. The first
 * two lead to the With them list ([onWith]); the mood tile opens a sheet with the full sentence, and
 * shows a number only when the line holds up ("≈ 0" when unclear, "–" when thin or empty).
 */
@Composable
internal fun StatTiles(page: PersonPage, today: LocalDate, moodLine: PersonLine, onWith: () -> Unit) {
    var sheet by rememberSaveable { mutableStateOf(false) }
    val moodCaption = stringResource(Res.string.tile_mood)
    val colors = LocalMoodColors.current
    val (moodValue, caption, valueColor) = when (moodLine) {
        is PersonLine.Holds -> Triple(
            signedFigures(moodLine.estimate, moodLine.low, moodLine.high)[0],
            moodCaption,
            if (moodLine.estimate > 0) colors.goodInk else colors.bad,
        )

        is PersonLine.Unclear -> Triple(stringResource(Res.string.tile_mood_unclear), moodCaption, Color.Unspecified)

        is PersonLine.Thin -> Triple(
            stringResource(Res.string.tile_empty),
            pluralStringResource(Res.plurals.tile_mood_needed, MIN_DAYS, MIN_DAYS),
            Color.Unspecified,
        )

        PersonLine.None -> Triple(stringResource(Res.string.tile_empty), stringResource(Res.string.tile_mood_no_days), Color.Unspecified)
    }
    // An empty or thin tile reads its caption ("Mood those days: 14 days needed"), never "–".
    val moodDescription = if (caption == moodCaption) "$moodCaption: $moodValue" else "$moodCaption: $caption"
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = Spacing.screen, vertical = Spacing.item).testTag("section-tiles"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.item),
    ) {
        StatTile(
            formatLastWith(page.lastWith, today),
            stringResource(Res.string.tile_last_with),
            onWith,
            Modifier.weight(1f).fillMaxHeight().testTag("tile-last-with"),
        )
        StatTile(daysWith(page).toString(), stringResource(Res.string.tile_days_with), onWith, Modifier.weight(1f).fillMaxHeight().testTag("tile-days-with"))
        StatTile(moodValue, caption, {
            sheet = true
        }, Modifier.weight(1f).fillMaxHeight().testTag("tile-mood"), valueColor = valueColor, description = moodDescription)
    }
    if (sheet) {
        AlertDialog(
            onDismissRequest = { sheet = false },
            title = { Text(stringResource(Res.string.mood_sheet_title)) },
            text = { Text(moodSentence(moodLine)) },
            confirmButton = { TextButton(onClick = { sheet = false }) { Text(stringResource(Res.string.mood_sheet_close)) } },
            modifier = Modifier.testTag("mood-sheet"),
        )
    }
}

/** The "Days with them" sentence (#58, #127), in the spec's words; never "causes". */
@Composable
private fun moodSentence(line: PersonLine): String = when (line) {
    PersonLine.None -> stringResource(Res.string.person_with_empty)

    is PersonLine.Thin -> stringResource(Res.string.person_mood_thin, line.have, MIN_DAYS)

    is PersonLine.Unclear -> stringResource(Res.string.person_mood_unclear, pluralStringResource(Res.plurals.person_mood_days, line.withDays, line.withDays))

    is PersonLine.Holds -> {
        val (shown, low, high) = signedFigures(line.estimate, line.low, line.high)
        stringResource(
            if (line.estimate > 0) Res.string.person_mood_better else Res.string.person_mood_worse,
            shown,
            low,
            high,
            pluralStringResource(Res.plurals.person_mood_days, line.withDays, line.withDays),
        )
    }
}

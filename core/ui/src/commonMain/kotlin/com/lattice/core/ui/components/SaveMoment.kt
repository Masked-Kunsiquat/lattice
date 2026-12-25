package com.lattice.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lattice.core.data.db.EntryKind
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.mood.Face
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.data.repository.MomentLine
import com.lattice.core.ui.components.face.MoodFace
import com.lattice.core.ui.photos.PhotoImage
import com.lattice.core.ui.platform.reducedMotion
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.moment_checkins_week
import com.lattice.core.ui.resources.moment_close
import com.lattice.core.ui.resources.moment_entries_week
import com.lattice.core.ui.resources.moment_logged
import com.lattice.core.ui.resources.moment_not_now
import com.lattice.core.ui.resources.moment_offer
import com.lattice.core.ui.resources.moment_remind_me
import com.lattice.core.ui.resources.moment_running
import com.lattice.core.ui.resources.moment_spoken
import com.lattice.core.ui.resources.moment_spoken_line
import com.lattice.core.ui.resources.moment_welcome_back
import com.lattice.core.ui.text.loggedWhen
import com.lattice.core.ui.theme.LocalMoodColors
import com.lattice.core.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * What the save moment shows (#125): the entry's [face] (else its first [photo], else 📓), the
 * local time it is for ([at]), its one true [line] (null when the read failed) and whether to make
 * the once-only reminder [offer].
 */
data class MomentUi(
    val face: Face?,
    val photo: PhotoRef?,
    val at: LocalDateTime,
    val line: MomentLine?,
    val offer: Boolean,
    /** When the save finished, which "Remind me" uses: never a backdated entry's time, nor the time of the answer. */
    val savedAt: LocalDateTime = at,
)

/** An entry with no mood or photo shows a notebook: content, like the faces, never a control. */
private const val NOTEBOOK = "\uD83D\uDCD3"

/** How long the moment stays when nothing is offered, in ms. */
const val MOMENT_MS = 1_200L
private const val RING_MS = 700

/** The smile opens within the grow-in, which the spring takes longer than this to settle. */
private const val MOUTH_MS = 400

/** The line in words: "First entry in 5 days. Welcome back", "😴 Sleep logged 4 days running", "3 check-ins this week". */
@Composable
fun momentLineText(line: MomentLine): String = when (line) {
    is MomentLine.WelcomeBack -> pluralStringResource(Res.plurals.moment_welcome_back, line.days, line.days)

    is MomentLine.Running -> pluralStringResource(Res.plurals.moment_running, line.days, line.emoji, line.label, line.days)

    is MomentLine.ThisWeek -> when (line.kind) {
        EntryKind.CHECKIN -> pluralStringResource(Res.plurals.moment_checkins_week, line.count, line.count)
        EntryKind.ENTRY -> pluralStringResource(Res.plurals.moment_entries_week, line.count, line.count)
    }
}

/**
 * A short, warm confirmation over the form after a new entry is saved (#125). The face grows in
 * with a ring filling in its mood colour; it ends after [MOMENT_MS] or on a tap, calling
 * [onFinished] exactly once. While [MomentUi.offer] is up it waits for [onRemindMe] or [onNotNow]
 * (each then finishes it), and a tap elsewhere does nothing. With reduced motion it shows still.
 * TalkBack reads the card as one announcement. Back is the screen's to handle.
 * [still] is reduced motion; only tests pass it.
 * The face is a 64 dp [MoodFace] whose mouth opens while it grows in and is done by the end of the grow-in.
 */
@Composable
fun SaveMoment(
    moment: MomentUi,
    today: LocalDate,
    onFinished: () -> Unit,
    onRemindMe: () -> Unit,
    onNotNow: () -> Unit,
    modifier: Modifier = Modifier,
    still: Boolean = reducedMotion(),
) {
    val finish by rememberUpdatedState(onFinished)
    var ended by remember { mutableStateOf(false) }
    val end = {
        if (!ended) {
            ended = true
            finish()
        }
    }
    val scale = remember { Animatable(if (still) 1f else 0.6f) }
    val sweep = remember { Animatable(if (still) 1f else 0f) }
    val mouth = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(still) {
        if (!still) {
            launch { scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)) }
            launch { mouth.animateTo(1f, tween(MOUTH_MS, easing = FastOutSlowInEasing)) }
            sweep.animateTo(1f, tween(RING_MS, easing = FastOutSlowInEasing))
        }
    }
    // With TalkBack on, the system recommends longer, so the announcement can be read to the end.
    val a11y = LocalAccessibilityManager.current
    val stay = remember(a11y) {
        a11y?.calculateRecommendedTimeoutMillis(MOMENT_MS, containsIcons = false, containsText = true, containsControls = false) ?: MOMENT_MS
    }
    if (!moment.offer) {
        LaunchedEffect(Unit) {
            delay(stay)
            end()
        }
    }
    val closeLabel = stringResource(Res.string.moment_close)
    val whenText = loggedWhen(moment.at, today)
    val lineText = moment.line?.let { momentLineText(it) }
    val spoken = if (lineText != null) {
        stringResource(Res.string.moment_spoken_line, whenText, lineText)
    } else {
        stringResource(Res.string.moment_spoken, whenText)
    }
    val ringColor = moment.face?.let { LocalMoodColors.current.of(it) } ?: MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .testTag("save-moment")
            // A tap closes it ("double tap to close"); it never reads as "disabled".
            .then(
                if (moment.offer) {
                    Modifier
                } else {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = closeLabel,
                        onClick = end,
                    )
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (moment.offer) {
            // While it asks, taps on the background go nowhere, never to the form underneath. A
            // sibling behind the content, so a press that moves inside a button is never consumed.
            Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
        }
        Column(
            // A short window or large text scrolls, so both answers stay reachable.
            Modifier.verticalScroll(rememberScrollState()).padding(Spacing.screen),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.screen),
        ) {
            Column(
                Modifier.clearAndSetSemantics {
                    contentDescription = spoken
                    liveRegion = LiveRegionMode.Polite
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.item),
            ) {
                Box(Modifier.size(144.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 6.dp.toPx()
                        val inset = stroke / 2
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        val topLeft = Offset(inset, inset)
                        drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                        drawArc(ringColor, -90f, 360f * sweep.value, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    Box(
                        Modifier.graphicsLayer {
                            scaleX = scale.value
                            scaleY = scale.value
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            moment.face != null -> MoodFace(moment.face, 64.dp, progress = mouth.value)

                            moment.photo != null -> PhotoImage(
                                moment.photo,
                                PhotoVariant.THUMB,
                                contentDescription = null,
                                modifier = Modifier.size(112.dp).clip(CircleShape),
                            )

                            else -> Text(NOTEBOOK, fontSize = 56.sp)
                        }
                    }
                }
                Text(stringResource(Res.string.moment_logged, whenText), style = MaterialTheme.typography.titleLarge)
                if (lineText != null) {
                    Text(
                        lineText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (moment.offer) {
                MomentOfferCard(
                    onRemindMe = {
                        if (!ended) {
                            onRemindMe()
                            end()
                        }
                    },
                    onNotNow = {
                        if (!ended) {
                            onNotNow()
                            end()
                        }
                    },
                )
            }
        }
    }
}

/**
 * The once-only reminder offer (#125): its question and the two answers. The save moment shows it
 * full screen and the timeline composer as a card; each callback is the answer, nothing more.
 */
@Composable
fun MomentOfferCard(onRemindMe: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.screen)) {
        Text(stringResource(Res.string.moment_offer), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.item)) {
            TextButton(onClick = onNotNow, modifier = Modifier.testTag("moment-not-now")) { Text(stringResource(Res.string.moment_not_now)) }
            Button(onClick = onRemindMe, modifier = Modifier.testTag("moment-remind-me")) { Text(stringResource(Res.string.moment_remind_me)) }
        }
    }
}

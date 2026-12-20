package com.lattice.debug

import android.os.Bundle
import android.content.ClipData
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.runtime.mutableStateListOf
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.decision.BooleanResult
import com.google.mlkit.genai.decision.DecisionMaker
import com.google.mlkit.genai.decision.DecisionMaking
import com.google.mlkit.genai.decision.ScoreResult
import com.google.mlkit.genai.decision.booleanQuestion
import com.google.mlkit.genai.decision.decisionRequest
import com.google.mlkit.genai.decision.scoreQuestion
import com.lattice.core.ui.theme.LatticeTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/**
 * SPIKE (debug builds only): try the ML Kit Decisions API (alpha, Gemini Nano v4) on journal-like
 * text. One request: a yes/no per kind of help an entry could use (the routing idea) and how positive it is. Results stay on screen; nothing is
 * logged or saved, and the samples are invented.
 */
class DecisionLabActivity : ComponentActivity() {
    private val client = lazy { DecisionMaking.getClient() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LatticeTheme {
                Surface(Modifier.fillMaxSize()) { DecisionLab { client.value } }
            }
        }
    }

    override fun onDestroy() {
        if (client.isInitialized()) client.value.close()
        super.onDestroy()
    }
}

private val SAMPLES = listOf(
    "Had lunch with Sam. She just started a new job at the bakery and is moving to Leeds in March.",
    "Sam's birthday is on the 14th. She keeps talking about wanting to try a pottery class.",
    "Haven't seen Jo in months. I really miss our Sunday walks.",
    "Slept badly, long day at work, too tired to cook. Ordered noodles.",
    "Mum's surgery went well. Her birthday is next Friday and she wants a new gardening book. I should call her more.",
)

@Composable
private fun DecisionLab(client: () -> DecisionMaker) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Checking…") }
    var featureStatus by remember { mutableStateOf<Int?>(null) }
    var text by remember { mutableStateOf(SAMPLES.first()) }
    // Every run this session, oldest first, as Markdown ready to paste back (round 4).
    val runs = remember { mutableStateListOf<String>() }
    val clipboard = LocalClipboard.current
    var busy by remember { mutableStateOf(false) }
    var perSentence by remember { mutableStateOf(false) }

    suspend fun refresh() {
        status = try {
            val s = client().checkStatus()
            featureStatus = s
            when (s) {
                FeatureStatus.AVAILABLE -> "Available"
                FeatureStatus.DOWNLOADABLE -> "Downloadable (tap Download)"
                FeatureStatus.DOWNLOADING -> "Downloading…"
                FeatureStatus.UNAVAILABLE -> "Unavailable on this device"
                else -> "Status $s"
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            "checkStatus failed: ${e.describe()}"
        }
    }

    fun run(label: String, block: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            val body = try {
                val start = TimeSource.Monotonic.markNow()
                val result = block()
                "took ${start.elapsedNow().inWholeMilliseconds} ms\n\n$result"
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                "failed: ${e.describe()}"
            } finally {
                busy = false
            }
            runs += "## ${runs.size + 1}. $label\n```\n$body\n```"
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Decisions lab (spike)", style = MaterialTheme.typography.headlineSmall)
        Text("Model: $status", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { scope.launch { refresh() } }, enabled = !busy) { Text("Check") }
            if (featureStatus == FeatureStatus.DOWNLOADABLE || featureStatus == FeatureStatus.DOWNLOADING) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        run("Download") {
                            var line = ""
                            client().download().collect { d ->
                                line = when (d) {
                                    is DownloadStatus.DownloadStarted -> "Started: ${d.bytesToDownload} bytes"
                                    is DownloadStatus.DownloadProgress -> "Downloaded ${d.totalBytesDownloaded} bytes"
                                    is DownloadStatus.DownloadCompleted -> "Completed"
                                    is DownloadStatus.DownloadFailed -> "Failed"
                                }
                                status = line
                            }
                            refresh()
                            line
                        }
                    },
                ) { Text("Download") }
            }
            OutlinedButton(onClick = { run("Warm-up") { client().warmup(); "Warmed up" } }, enabled = !busy) { Text("Warm up") }
        }

        Text("Samples (invented)", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SAMPLES.forEachIndexed { i, s -> OutlinedButton(onClick = { text = s }) { Text("${i + 1}") } }
        }
        OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Entry") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = perSentence, onCheckedChange = { perSentence = it })
            Text("Per sentence")
        }
        Button(onClick = { run("Decide: ${sampleName(text)}, ${if (perSentence) "per sentence" else "whole entry"}") { decide(client(), text, perSentence) } }, enabled = !busy && text.isNotBlank()) {
            Text(if (busy) "Working…" else "Decide")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = runs.isNotEmpty(),
                onClick = {
                    val all = "# $ROUND\n\n" + runs.joinToString("\n\n")
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Decisions lab", all))) }
                },
            ) { Text("Copy all (${runs.size})") }
            OutlinedButton(onClick = { runs.clear() }, enabled = runs.isNotEmpty() && !busy) { Text("Clear") }
        }
        SelectionContainer { Text(runs.joinToString("\n\n"), style = MaterialTheme.typography.bodyMedium) }
    }
}

/** Round 3: yes at or above this, and "not sure" within [UNSURE] of the middle. Leans to yes: a later step re-checks. */
private const val THRESHOLD = 0.4f
private const val UNSURE = 0.1f

private suspend fun decide(client: DecisionMaker, text: String, perSentence: Boolean): String {
    if (!perSentence) {
        val response = client.decide(routeRequest(text, withMood = true))
        val routes = response.results.filterIsInstance<BooleanResult>()
        val mood = response.results.filterIsInstance<ScoreResult>().firstOrNull()
        return buildString {
            appendLine("Routes: ${routes.yesList()}")
            routes.sortedByDescending { it.probabilityTrue }.forEach { appendLine("  ${it.line()}") }
            if (mood != null) {
                appendLine()
                // The level is counted from 0.
                appendLine("Mood: ${MOODS.getOrElse(mood.mostLikelyLevel) { "?" }} (${mood.mostLikelyLevel + 1} of 5)")
                append("  ").append(MOODS.zip(mood.probabilities).joinToString("  ") { (m, p) -> "$m ${p.pct()}" })
            }
        }
    }
    val sentences = SENTENCE_END.split(text.trim()).map { it.trim() }.filter { it.isNotEmpty() }
    val all = mutableListOf<BooleanResult>()
    val lines = sentences.mapIndexed { i, sentence ->
        val start = TimeSource.Monotonic.markNow()
        val routes = client.decide(routeRequest(sentence, withMood = false)).results.filterIsInstance<BooleanResult>()
        all += routes
        val ms = start.elapsedNow().inWholeMilliseconds
        "${i + 1}. \"${sentence.take(48)}${if (sentence.length > 48) "…" else ""}\" ($ms ms)\n   ${routes.yesList()}" +
            routes.filter { it.probabilityTrue >= THRESHOLD - UNSURE }.sortedByDescending { it.probabilityTrue }
                .joinToString("") { "\n     ${it.line()}" }
    }
    val union = all.filter { it.probabilityTrue >= THRESHOLD }.map { it.questionId }.distinct()
    return "Routes over the entry: ${union.joinToString(", ").ifEmpty { "none" }}\n\n" + lines.joinToString("\n\n")
}

private fun routeRequest(text: String, withMood: Boolean) = decisionRequest(text) {
    for (r in ROUTES) booleanQuestion(r.id, r.question, r.yes, r.no, THRESHOLD)
    if (withMood) scoreQuestion("mood", "How positive is the writer's mood?") { MOODS.forEach { level(it) } }
}

private fun List<BooleanResult>.yesList(): String =
    filter { it.probabilityTrue >= THRESHOLD }.joinToString(", ") { it.questionId }.ifEmpty { "none" }

private fun BooleanResult.line(): String {
    val p = probabilityTrue
    val verdict = when {
        p >= THRESHOLD + UNSURE -> "yes"
        p >= THRESHOLD - UNSURE -> "not sure"
        else -> "no"
    }
    return "$questionId: $verdict, p(yes) ${p.pct()}"
}

private val SENTENCE_END = Regex("(?<=[.!?])\\s+|\\n+")

private const val ROUND = "Decisions lab, round 4: labelled answers"

private data class Route(val id: String, val question: String, val yes: String, val no: String)

/**
 * Round 4: each answer is described, as round 1's 90% question was (rounds 2 and 3 used bare "Yes"/"No").
 * The date question is round 3's, the keep-in-touch one round 2's, which were the cleanest.
 */
private val ROUTES = listOf(
    Route(
        "person_detail", "Does this entry state a fact about another person, not only about the writer?",
        "Yes, it says something about another person", "No, only about the writer or what happened",
    ),
    Route(
        "date", "Does this mention a birthday, anniversary or other date for someone?",
        "Yes, it names a date or day that matters to someone", "No date that matters to anyone",
    ),
    Route(
        "gift", "Does this entry hint at a gift idea for another person?",
        "Yes, it says what someone wants, loves or would like to try", "No, nothing someone would like to receive",
    ),
    Route(
        "keep_in_touch", "Does the writer miss someone, or say they haven't seen or talked to someone in a while?",
        "Yes, the writer misses someone or hasn't seen them lately", "No, nobody is missed",
    ),
)

/** "sample 3" for an unchanged sample, else the start of the text. */
private fun sampleName(text: String): String =
    SAMPLES.indexOf(text).let { i -> if (i >= 0) "sample ${i + 1}" else "custom \"${text.take(40)}${if (text.length > 40) "…" else ""}\"" }

private val MOODS = listOf("very negative", "negative", "neutral", "positive", "very positive")

private fun Float.pct(): String = "${"%.0f".format(this * 100)}%"

private fun Throwable.describe(): String =
    if (this is GenAiException) "GenAiException(${errorCode})" else this::class.simpleName.orEmpty()

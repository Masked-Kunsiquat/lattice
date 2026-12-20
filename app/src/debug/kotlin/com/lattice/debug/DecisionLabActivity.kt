package com.lattice.debug

import android.os.Bundle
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
    var output by remember { mutableStateOf("") }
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
            output = try {
                val start = TimeSource.Monotonic.markNow()
                val result = block()
                "$label took ${start.elapsedNow().inWholeMilliseconds} ms\n\n$result"
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                "$label failed: ${e.describe()}"
            } finally {
                busy = false
            }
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
        Button(onClick = { run("Decide") { decide(client(), text, perSentence) } }, enabled = !busy && text.isNotBlank()) {
            Text(if (busy) "Working…" else "Decide")
        }
        SelectionContainer { Text(output, style = MaterialTheme.typography.bodyMedium) }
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
    for ((id, question) in ROUTES) booleanQuestion(id, question, "Yes", "No", THRESHOLD)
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

/** Round 3: short questions, one idea each (a long list in one question scored far lower). */
private val ROUTES = listOf(
    "person_detail" to "Does this tell something about another person?",
    "date" to "Does this mention a birthday, anniversary or other date for someone?",
    "gift" to "Does this mention something another person wants or would love?",
    "keep_in_touch" to "Does the writer miss someone or want to see or call them more?",
)

private val MOODS = listOf("very negative", "negative", "neutral", "positive", "very positive")

private fun Float.pct(): String = "${"%.0f".format(this * 100)}%"

private fun Throwable.describe(): String =
    if (this is GenAiException) "GenAiException(${errorCode})" else this::class.simpleName.orEmpty()

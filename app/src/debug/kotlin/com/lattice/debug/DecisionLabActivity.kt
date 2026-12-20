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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
        Button(onClick = { run("Decide") { decide(client(), text) } }, enabled = !busy && text.isNotBlank()) {
            Text(if (busy) "Working…" else "Decide")
        }
        SelectionContainer { Text(output, style = MaterialTheme.typography.bodyMedium) }
    }
}

private suspend fun decide(client: DecisionMaker, text: String): String {
    // One yes/no per route (round 2): an entry can need two kinds of help, and "none" is every answer
    // being no. A forced choice picked a route even for an entry only about the writer.
    val request = decisionRequest(text) {
        for ((id, question) in ROUTES) {
            booleanQuestion(id, question, "Yes", "No")
        }
        scoreQuestion("mood", "How positive is the writer's mood in this entry?") {
            MOODS.forEach { level(it) }
        }
    }
    val response = client.decide(request)
    val routes = response.results.filterIsInstance<BooleanResult>()
    val yes = routes.filter { it.value }.joinToString(", ") { it.questionId }.ifEmpty { "none" }
    val mood = response.results.filterIsInstance<ScoreResult>().firstOrNull()
    return buildString {
        appendLine("Routes: $yes")
        routes.sortedByDescending { it.probabilityTrue }.forEach { r ->
            appendLine("  ${r.questionId}: ${if (r.value) "yes" else "no"}, p(yes) ${r.probabilityTrue.pct()}, confidence ${r.confidence.pct()}")
        }
        if (mood != null) {
            appendLine()
            // The level is counted from 0.
            appendLine("Mood: ${MOODS.getOrElse(mood.mostLikelyLevel) { "?" }} (${mood.mostLikelyLevel + 1} of 5, confidence ${mood.confidence.pct()})")
            append("  ").append(MOODS.zip(mood.probabilities).joinToString("  ") { (m, p) -> "$m ${p.pct()}" })
        }
    }
}

private val ROUTES = listOf(
    "person_detail" to "Does this entry say something about another person: what they like or dislike, their family, work, health or plans?",
    "date" to "Does this entry mention a date worth remembering for another person, such as a birthday, anniversary, move or event?",
    "gift" to "Does this entry hint at a gift idea for another person: something they want, love or want to try?",
    "keep_in_touch" to "Does the writer miss someone, or say they haven't seen or talked to someone in a while?",
)

private val MOODS = listOf("very negative", "negative", "neutral", "positive", "very positive")

private fun Float.pct(): String = "${"%.0f".format(this * 100)}%"

private fun Throwable.describe(): String =
    if (this is GenAiException) "GenAiException(${errorCode})" else this::class.simpleName.orEmpty()

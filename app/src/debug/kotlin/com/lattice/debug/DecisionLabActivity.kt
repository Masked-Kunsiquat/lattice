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
import com.google.mlkit.genai.decision.ChoiceResult
import com.google.mlkit.genai.decision.DecisionMaker
import com.google.mlkit.genai.decision.DecisionMaking
import com.google.mlkit.genai.decision.ScoreResult
import com.google.mlkit.genai.decision.booleanQuestion
import com.google.mlkit.genai.decision.choiceQuestion
import com.google.mlkit.genai.decision.decisionRequest
import com.google.mlkit.genai.decision.scoreQuestion
import com.lattice.core.ui.theme.LatticeTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/**
 * SPIKE (debug builds only): try the ML Kit Decisions API (alpha, Gemini Nano v4) on journal-like
 * text. Three questions in one request: what kind of help an entry could use (the routing idea), whether
 * it states a fact about another person, and how positive it is. Results stay on screen; nothing is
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
    val request = decisionRequest(text) {
        choiceQuestion("route", "What kind of help could this journal entry use?") {
            option("person_detail", "It tells something about another person: what they like or dislike, their family, work or plans")
            option("date", "It mentions a date worth remembering for someone: a birthday, anniversary, move or event")
            option("gift", "It contains a gift idea for someone")
            option("keep_in_touch", "The writer misses someone or hasn't seen them in a while")
            option("none", "None of these")
        }
        booleanQuestion(
            "fact",
            "Does this entry state a fact about another person, not only about the writer?",
            "Yes, it says something about another person",
            "No, only about the writer or what happened",
        )
        scoreQuestion("mood", "How positive is the writer's mood in this entry?") {
            level("very negative"); level("negative"); level("neutral"); level("positive"); level("very positive")
        }
    }
    val response = client.decide(request)
    return response.results.joinToString("\n\n") { r ->
        when (r) {
            is ChoiceResult -> "Route: ${r.selectedLabel} (confidence ${r.confidence.pct()})\n" +
                r.probabilities.entries.sortedByDescending { it.value }.joinToString("\n") { "  ${it.key}: ${it.value.pct()}" }
            is BooleanResult -> "Fact about another person: ${r.value} (p(true) ${r.probabilityTrue.pct()}, confidence ${r.confidence.pct()})"
            is ScoreResult -> "Mood: level ${r.mostLikelyLevel} of 5, score ${"%.2f".format(r.score)} (confidence ${r.confidence.pct()})\n  " +
                r.probabilities.joinToString("  ") { it.pct() }
            else -> "${r.questionId}: $r"
        }
    }
}

private fun Float.pct(): String = "${"%.0f".format(this * 100)}%"

private fun Throwable.describe(): String =
    if (this is GenAiException) "GenAiException(${errorCode})" else this::class.simpleName.orEmpty()

package com.lattice.debug

import android.content.Context
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.decision.BooleanResult
import com.google.mlkit.genai.decision.DecisionMaker
import com.google.mlkit.genai.decision.booleanQuestion
import com.google.mlkit.genai.decision.decisionRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.Writer
import kotlin.time.TimeSource

/**
 * SPIKE (debug builds only): runs a whole round unattended and writes every raw probability to a
 * file, one JSON object a line, for `tools/decisions/score.py` to judge on the computer. A round is
 * `decisions/<name>.json` in the app's external files folder (pushed, so new questions need no
 * rebuild) or, failing that, in the assets. Invented entries only: never point it at the journal.
 */
class DecisionRound(private val context: Context, private val client: DecisionMaker) {
    private val folder = File(context.getExternalFilesDir(null), "decisions")

    suspend fun run(name: String, progress: (String) -> Unit): String = withContext(Dispatchers.IO) {
        require(ROUND_NAME.matches(name)) { "bad round name" }
        folder.mkdirs()
        val pushed = File(folder, "$name.json")
        val source = if (pushed.exists()) pushed.readText() else context.assets.open("decisions/$name.json").bufferedReader().use { it.readText() }
        val doc = JSONObject(source)
        val questions = doc.getJSONArray("questions").arrays().map { q -> List(4) { q.getString(it) } }
        val cases = doc.getJSONArray("cases").objects()
        val out = File(folder, "$name.results.jsonl")
        var requests = 0
        var errors = 0
        val start = TimeSource.Monotonic.markNow()
        out.bufferedWriter().use { w ->
            try {
                val status = client.checkStatus()
                if (status != FeatureStatus.AVAILABLE) error("the model is not available (status $status)")
                client.warmup()
                w.row(JSONObject().put("warmup_ms", start.elapsedNow().inWholeMilliseconds))
                for ((i, c) in cases.withIndex()) {
                    val text = c.getString("text")
                    val units = buildList {
                        // Five to a request: the first five are the configuration under test, always together.
                        questions.chunked(QUESTIONS_PER_REQUEST).forEach { add(Triple("whole", text, it)) }
                        if (c.getString("tag") == "long") {
                            SENTENCES.split(text).forEachIndexed { n, s -> add(Triple("s${n + 1}", s, questions.take(QUESTIONS_PER_REQUEST))) }
                        }
                    }
                    for ((unit, unitText, asked) in units) {
                        requests++
                        if (!ask(w, c.getString("id"), unit, unitText, asked)) errors++
                    }
                    if (i % 5 == 0) {
                        w.flush()
                        progress("${i + 1} of ${cases.size} entries, $errors errors")
                    }
                }
                w.row(summary("done", requests, errors, start))
            } catch (e: CancellationException) {
                w.row(summary("stopped", requests, errors, start))
                throw e
            } catch (e: Exception) {
                w.row(summary("failed", requests, errors, start).put("error", e.describe()))
                throw e
            }
        }
        "Finished: $requests requests, $errors errors, ${start.elapsedNow().inWholeSeconds} s"
    }

    /** One request, tried [TRIES] times (AICore can be busy). False if it never answered. */
    private suspend fun ask(w: Writer, id: String, unit: String, text: String, asked: List<List<String>>): Boolean {
        var failure = ""
        repeat(TRIES) { attempt ->
            if (attempt > 0) delay(RETRY_MS shl attempt)
            try {
                val begun = TimeSource.Monotonic.markNow()
                val answers = client.decide(decisionRequest(text) { for (q in asked) booleanQuestion(q[0], q[1], q[2], q[3], 0.5f) })
                    .results.filterIsInstance<BooleanResult>()
                val p = JSONObject()
                answers.forEach { p.put(it.questionId, it.probabilityTrue.toDouble()) }
                w.row(JSONObject().put("case", id).put("unit", unit).put("ms", begun.elapsedNow().inWholeMilliseconds).put("p", p))
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e.describe()
            }
        }
        w.row(JSONObject().put("case", id).put("unit", unit).put("error", failure))
        return false
    }

    private fun summary(end: String, requests: Int, errors: Int, start: TimeSource.Monotonic.ValueTimeMark) =
        JSONObject().put("end", end).put("requests", requests).put("errors", errors).put("total_ms", start.elapsedNow().inWholeMilliseconds)

    private fun Writer.row(o: JSONObject) { write(o.toString()); write("\n") }

    private fun JSONArray.arrays(): List<JSONArray> = List(length()) { getJSONArray(it) }
    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

    private fun Exception.describe(): String =
        if (this is GenAiException) "GenAiException($errorCode)" else "${this::class.simpleName}: ${message.orEmpty()}"

    private companion object {
        val ROUND_NAME = Regex("[A-Za-z0-9_-]{1,40}")
        val SENTENCES = Regex("(?<=[.!?])\\s+")
        const val QUESTIONS_PER_REQUEST = 5
        const val TRIES = 4
        const val RETRY_MS = 500L
    }
}

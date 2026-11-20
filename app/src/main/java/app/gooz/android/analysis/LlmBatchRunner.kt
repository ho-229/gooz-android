package app.gooz.android.analysis

import app.gooz.android.map.VenueMap
import app.gooz.android.network.postJson
import kotlinx.coroutines.*
import org.json.JSONObject

internal data class LlmProgress(val processed: Int, val total: Int, val batchSize: Int, val retrySeconds: Long? = null)
internal data class LlmRunResult(val completed: Int, val remaining: Int, val failure: LlmFailure? = null)

/** Sequential batches avoid bursts; successful accounts are committed before the next request. */
internal class LlmBatchRunner(
    private val venue: VenueMap,
    private val request: suspend (List<LlmInput>) -> JSONObject,
    private val save: suspend (LlmInput, JSONObject) -> Unit,
    private val progress: suspend (LlmProgress) -> Unit,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val onRejected: (LlmInput) -> Unit = {},
) {
    suspend fun run(inputs: List<LlmInput>): LlmRunResult {
        val queue = ArrayDeque(LlmBatch.plan(inputs, venue))
        var processed = 0; var completed = 0
        var lastFailure: LlmFailure? = null
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val batch = queue.removeFirst()
            var retries = 0
            var json: JSONObject? = null
            while (true) {
                progress(LlmProgress(processed, inputs.size, batch.size))
                try { json = request(batch); break }
                catch (error: Exception) {
                    if (error is CancellationException) throw error
                    val failure = LlmFailure.from(error)
                    if (failure.problem in setOf(LlmProblem.RATE_LIMIT, LlmProblem.SERVICE) && retries < 2) {
                        val wait = failure.retrySeconds ?: (2L shl retries)
                        if (wait <= 60) {
                            progress(LlmProgress(processed, inputs.size, batch.size, wait))
                            pause(wait * 1000); retries++; continue
                        }
                    }
                    // Only an input-context rejection can benefit from automatic splitting.
                    // A truncated completion has already consumed output tokens; splitting can
                    // repeatedly exhaust a thinking model's budget without producing any result.
                    if (failure.problem == LlmProblem.CONTEXT) {
                        if (batch.size > 1) {
                            val middle = batch.size / 2
                            queue.addFirst(batch.drop(middle)); queue.addFirst(batch.take(middle))
                        } else { processed++; lastFailure = failure }
                        break
                    }
                    return LlmRunResult(completed, inputs.size - completed, failure)
                }
            }
            if (json == null) continue
            currentCoroutineContext().ensureActive()
            val results = try { LlmBatch.results(json, batch, venue) }
            catch (_: Exception) { return LlmRunResult(completed, inputs.size - completed, LlmFailure(LlmProblem.RESPONSE)) }
            for (input in batch) {
                currentCoroutineContext().ensureActive()
                val result = results[input.id]
                if (result != null) {
                    try { save(input, result) }
                    catch (error: Exception) {
                        if (error is CancellationException) throw error
                        return LlmRunResult(completed, inputs.size - completed, LlmFailure(LlmProblem.STORAGE))
                    }
                    if (!input.truncated) completed++ else lastFailure = LlmFailure(LlmProblem.CONTEXT)
                } else { lastFailure = LlmFailure(LlmProblem.RESPONSE); onRejected(input) }
                processed++
            }
        }
        return LlmRunResult(completed, inputs.size - completed, lastFailure)
    }
}

internal suspend fun requestLlmBatch(config: LlmConfig, inputs: List<LlmInput>, venue: VenueMap, onResponse: suspend (JSONObject) -> Unit = {}): JSONObject {
    val endpoint = config.endpoint()
    val body = LlmBatch.request(config, inputs, venue)
    val json = postJson(endpoint, body, mapOf("Authorization" to "Bearer ${config.apiKey}"), timeout = 180_000)
    onResponse(json)
    return LlmAssist.response(json)
}

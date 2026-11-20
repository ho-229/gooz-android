package app.gooz.android.analysis

import app.gooz.android.data.dataJson
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import org.json.JSONObject

enum class AiRunStatus { RUNNING, FINISHED, PARTIAL, FAILED, STOPPED, INTERRUPTED }
enum class AiOutcome { ADDED, EXISTING, NO_MATCH, REJECTED, PROTECTED, INCOMPLETE }
@Serializable
data class AiPlace(val booth: String, val day: Int?)
@Serializable
data class AiResultRow(val key: String, val name: String, val outcome: AiOutcome, val locations: List<AiPlace> = emptyList())

/** Local run receipt. Never contains a key, full prompt, raw server error or model response. */
@Serializable
data class AiRunReport(
    @Required val startedAt: Long = System.currentTimeMillis(),
    val event: String = "",
    val model: String = "",
    val endpoint: String = "",
    val total: Int = 0,
    val cached: Int = 0,
    val requests: Int = 0,
    val responses: Int = 0,
    val completed: Int = 0,
    val remaining: Int = 0,
    val inputTokens: Long? = null,
    val outputTokens: Long? = null,
    val status: AiRunStatus = AiRunStatus.RUNNING,
    val problem: String? = null,
    val httpStatus: Int? = null,
    val durationMs: Long = 0,
    val rows: List<AiResultRow> = emptyList(),
    val truncatedResponses: Int = 0,
    val reasoningTokens: Long? = null,
) {
    fun received(json: JSONObject): AiRunReport {
        val usage = json.optJSONObject("usage")
        fun total(previous: Long?, field: String): Long? = if (usage?.has(field) == true && !usage.isNull(field))
            (previous ?: 0L) + usage.optLong(field).coerceAtLeast(0) else previous
        val details = usage?.optJSONObject("completion_tokens_details")
        val reasoning = if (details?.has("reasoning_tokens") == true && !details.isNull("reasoning_tokens"))
            (reasoningTokens ?: 0L) + details.optLong("reasoning_tokens").coerceAtLeast(0) else reasoningTokens
        val truncated = json.optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason") == "length"
        return copy(responses = responses + 1, inputTokens = total(inputTokens, "prompt_tokens"), outputTokens = total(outputTokens, "completion_tokens"),
            truncatedResponses = truncatedResponses + if (truncated) 1 else 0, reasoningTokens = reasoning)
    }
    fun encode(): String = dataJson.encodeToString(this)

    companion object {
        fun decode(text: String): AiRunReport = dataJson.decodeFromString<AiRunReport>(text).also {
            require(it.rows.size <= 50_000)
        }
    }
}

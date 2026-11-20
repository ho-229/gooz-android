package app.gooz.android

import app.gooz.android.analysis.*
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class AiRunReportTest {
    @Test fun truncatedResponsesAndReasoningUsageNeverCountAsCompletedAccounts() {
        val raw = JSONObject().put("usage", JSONObject().put("prompt_tokens", 6542).put("completion_tokens", 16_384)
            .put("completion_tokens_details", JSONObject().put("reasoning_tokens", 16_384)))
            .put("choices", JSONArray().put(JSONObject().put("finish_reason", "length")
                .put("message", JSONObject().put("content", "").put("reasoning_content", "private reasoning"))))
        val report = AiRunReport(total = 250, remaining = 250, requests = 4).received(raw).received(raw).received(raw)
        assertEquals(3, report.responses)
        assertEquals(3, report.truncatedResponses)
        assertEquals(49_152L, report.outputTokens)
        assertEquals(49_152L, report.reasoningTokens)
        assertEquals(0, report.completed)
        assertEquals(250, report.remaining)
        assertTrue(report.rows.isEmpty())
        assertFalse(report.encode().contains("private reasoning"))
        assertEquals(report, AiRunReport.decode(report.encode()))
        assertEquals(report.reasoningTokens, report.received(JSONObject()).reasoningTokens)
        val previous = JSONObject(report.encode()).apply { remove("reasoningTokens"); remove("truncatedResponses") }
        assertNull(AiRunReport.decode(previous.toString()).reasoningTokens)
        assertEquals(0, AiRunReport.decode(previous.toString()).truncatedResponses)
    }
    @Test fun receiptPreservesEmptyResultsFailuresAndUsageWithoutRawResponse() {
        val raw = JSONObject().put("usage", JSONObject().put("prompt_tokens", 200).put("completion_tokens", 50))
            .put("message", "untrusted response text")
        val report = AiRunReport(event = "C109", model = "custom", requests = 2, rows = listOf(
            AiResultRow("x:1", "Artist", AiOutcome.ADDED, listOf(AiPlace("西あ31ab", 1))),
            AiResultRow("x:2", "Other artist", AiOutcome.NO_MATCH)), status = AiRunStatus.PARTIAL, problem = LlmProblem.AUTH.name, httpStatus = 401)
            .received(raw).received(JSONObject())
        assertEquals(2, report.responses)
        assertEquals(200L, report.inputTokens)
        assertEquals(50L, report.outputTokens)
        assertEquals(report, AiRunReport.decode(report.encode()))
        assertFalse(report.encode().contains("untrusted response text"))
        assertNull(AiRunReport().received(JSONObject()).inputTokens)
    }
}

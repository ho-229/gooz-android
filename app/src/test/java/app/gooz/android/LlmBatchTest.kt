package app.gooz.android

import app.gooz.android.analysis.*
import app.gooz.android.data.*
import app.gooz.android.map.VenueMap
import app.gooz.android.network.*
import app.gooz.android.transfer.LanHttpServer
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.SocketTimeoutException

class LlmBatchTest {
    private val venue = fixtureVenue("c109")
    private fun accounts(count: Int) = (0 until count).map { account().copy(platformUserId = "$it", displayName = "C109 1日目 西あ31ab", bio = "", pinnedPosts = emptyList()) }
    private fun response(inputs: List<LlmInput>) = JSONObject().put("accounts", JSONArray(inputs.map {
        JSONObject().put("id", it.id).put("locations", JSONArray())
    }))
    private fun location(quote: String, source: String = "name") = JSONObject().put("edition", "C109").put("day", 1).put("booth", "西あ31ab").put("source", source).put("quote", quote)

    @Test fun shortProfilesAreBatchedWithoutHistoryAndLongUnicodeIsBounded() {
        val inputs = LlmBatch.prepare(accounts(19))
        val plan = LlmBatch.plan(inputs, venue)
        assertEquals(listOf(19), plan.map { it.size })
        assertTrue(LlmBatch.plan(LlmBatch.prepare(accounts(120)), venue).first().size > 8)
        val config = LlmConfig("https://api.example.test/v1", "secret", "custom")
        plan.forEach { batch ->
            assertTrue(LlmBatch.inputBytes(batch, venue) <= LlmBatch.INPUT_BYTES)
            val request = LlmBatch.request(config, batch, venue)
            assertEquals(2, request.getJSONArray("messages").length())
            assertFalse(request.toString().contains("secret"))
        }
        val long = accounts(3).map { it.copy(bio = "日常😀\u0000".repeat(3000) + "C109 1日目 西あ31ab", pinnedPosts = listOf(ProfilePost("p", "雑記".repeat(12000) + "C109 1日目 西あ31ab"))) }
        val clipped = LlmBatch.prepare(long)
        assertTrue(clipped.all { it.truncated })
        assertTrue(clipped.all { it.text.values.joinToString().contains("C109 1日目 西あ31ab") })
        LlmBatch.plan(clipped, venue).forEach { assertTrue(LlmBatch.inputBytes(it, venue) <= LlmBatch.INPUT_BYTES) }
        val fullBio = accounts(1).single().copy(bio = "あ".repeat(1000))
        assertFalse(LlmBatch.prepare(listOf(fullBio)).single().truncated)
        val escaping = LlmBatch.prepare(accounts(1).map { it.copy(bio = "\"".repeat(10000)) })
        assertTrue(LlmBatch.inputBytes(LlmBatch.plan(escaping, venue).single(), venue) <= LlmBatch.INPUT_BYTES)
    }

    @Test fun resultOrderNeverTransfersEvidenceAcrossAccountsAndBadEntriesAreIsolated() {
        val inputs = LlmBatch.prepare(accounts(3).mapIndexed { i, a -> a.copy(displayName = "Artist$i C109 1日目 西あ31ab") })
        val good = JSONObject().put("id", "a2").put("locations", JSONArray().put(location(inputs[2].account.displayName!!)))
        val wrong = JSONObject().put("id", "a0").put("locations", JSONArray().put(location(inputs[1].account.displayName!!)))
        val rows = JSONArray().put(good).put(wrong).put(JSONObject().put("id", "a1").put("locations", JSONArray())).put(JSONObject().put("id", "a1").put("locations", JSONArray()))
        assertEquals(setOf("a2"), LlmBatch.results(JSONObject().put("accounts", rows), inputs, venue).keys)
        assertTrue(LlmBatch.results(response(inputs.take(1)), inputs, venue).containsKey("a0"))
    }

    @Test fun validAccountsPersistEvenWhenOneResponseIsMissingAndNextBatchContinues() = runBlocking {
        val inputs = LlmBatch.prepare(accounts(70)); val saved = mutableListOf<String>(); val calls = mutableListOf<Int>()
        val result = LlmBatchRunner(venue, { batch -> calls += batch.size; response(if (calls.size == 1) batch.dropLast(1) else batch) },
            { input, _ -> saved += input.id }, {}).run(inputs)
        assertTrue(calls.size > 1); assertEquals(70, calls.sum()); assertEquals(69, saved.size)
        assertEquals(69, result.completed); assertEquals(1, result.remaining); assertEquals(LlmProblem.RESPONSE, result.failure?.problem)
    }

    @Test fun contextRejectionSplitsOnlyAffectedBatch() = runBlocking {
        val calls = mutableListOf<Int>(); val saved = mutableListOf<String>()
        val result = LlmBatchRunner(venue, { batch -> calls += batch.size; if (batch.size > 2) throw LlmFailure(LlmProblem.CONTEXT); response(batch) },
            { input, _ -> saved += input.id }, {}).run(LlmBatch.prepare(accounts(8)))
        assertEquals(listOf(8, 4, 2, 2, 4, 2, 2), calls)
        assertEquals(8, saved.toSet().size); assertEquals(8, result.completed); assertNull(result.failure)
    }

    @Test fun outputExhaustionStopsWithoutSplittingOrRepeatingPaidRequests() = runBlocking {
        val inputs = LlmBatch.prepare(accounts(120))
        for (successfulBatches in 0..1) {
            var calls = 0; val saved = mutableListOf<String>()
            val result = LlmBatchRunner(venue, { batch ->
                calls++
                if (calls > successfulBatches) throw LlmFailure(LlmProblem.TRUNCATED)
                response(batch)
            }, { input, _ -> saved += input.id }, {}).run(inputs)
            val expected = LlmBatch.plan(inputs, venue).take(successfulBatches).flatten().map { it.id }
            assertEquals(successfulBatches + 1, calls)
            assertEquals(expected, saved)
            assertEquals(expected.size, result.completed)
            assertEquals(inputs.size - expected.size, result.remaining)
            assertEquals(LlmProblem.TRUNCATED, result.failure?.problem)
        }
    }

    @Test fun deepSeekExtractionDisablesThinkingOnlyOnSupportedOfficialModels() {
        val inputs = LlmBatch.prepare(accounts(2))
        for (url in listOf("https://api.deepseek.com", "https://api.deepseek.com/v1/", "https://api.deepseek.com/chat/completions")) {
            for (model in listOf("deepseek-flash", "deepseek-v4-pro")) {
                val body = LlmBatch.request(LlmConfig(url, "test-key", model), inputs, venue)
                assertEquals("disabled", body.getJSONObject("thinking").getString("type"))
                assertFalse(body.has("reasoning_effort"))
                assertEquals(16_384, body.getInt("max_tokens"))
            }
        }
        for ((url, model) in listOf("https://api.example.test/v1" to "deepseek-flash",
            "https://api.deepseek.com.example.test" to "deepseek-flash", "https://api.deepseek.com" to "custom-model")) {
            val body = LlmBatch.request(LlmConfig(url, "test-key", model), inputs, venue)
            assertFalse(body.has("thinking"))
            assertFalse(body.has("reasoning_effort"))
        }
    }

    @Test fun rateLimitRetriesAreBoundedRespectDelayAndQuotaNeverRetries() = runBlocking {
        val waits = mutableListOf<Long>(); var calls = 0
        val result = LlmBatchRunner(venue, { calls++; throw HttpFailure(429, "rate_limit_exceeded", retryAfterSeconds = 7) }, { _, _ -> fail() }, {}, { waits += it }).run(LlmBatch.prepare(accounts(8)))
        assertEquals(3, calls); assertEquals(listOf(7000L, 7000L), waits); assertEquals(LlmProblem.RATE_LIMIT, result.failure?.problem)
        for (error in listOf(HttpFailure(429, "insufficient_quota"), HttpFailure(401), HttpFailure(404), SocketTimeoutException())) {
            calls = 0
            LlmBatchRunner(venue, { calls++; throw error }, { _, _ -> fail() }, {}, { fail() }).run(LlmBatch.prepare(accounts(12)))
            assertEquals(1, calls)
        }
        calls = 0
        LlmBatchRunner(venue, { calls++; throw HttpFailure(429, retryAfterSeconds = 120) }, { _, _ -> fail() }, {}, { fail() }).run(LlmBatch.prepare(accounts(8)))
        assertEquals(1, calls)
    }

    @Test fun cancellationCannotWriteLateResultsAndStopsBackoff() = runBlocking {
        val started = CompletableDeferred<Unit>(); var writes = 0
        val job = launch {
            LlmBatchRunner(venue, { started.complete(Unit); awaitCancellation() }, { _, _ -> writes++ }, {}).run(LlmBatch.prepare(accounts(8)))
        }
        started.await(); job.cancelAndJoin(); assertEquals(0, writes)
        val waiting = CompletableDeferred<Unit>()
        val retry = launch {
            LlmBatchRunner(venue, { throw HttpFailure(429) }, { _, _ -> writes++ }, {}, { waiting.complete(Unit); awaitCancellation() }).run(LlmBatch.prepare(accounts(8)))
        }
        waiting.await(); retry.cancelAndJoin(); assertEquals(0, writes)
    }

    @Test fun incompleteInputNeverBecomesACompleteCachedResult() = runBlocking {
        val input = LlmBatch.prepare(accounts(1).map { it.copy(bio = "C109 あ".repeat(4000)) })
        var complete = true
        val result = LlmBatchRunner(venue, { response(it) }, { _, json -> complete = json.getBoolean("complete") }, {}).run(input)
        assertFalse(complete); assertEquals(0, result.completed); assertEquals(1, result.remaining)
    }

    @Test fun apiEnvelopeDistinguishesTruncationRefusalAndMalformedJson() {
        fun envelope(reason: String, content: String) = JSONObject().put("choices", JSONArray().put(JSONObject().put("finish_reason", reason).put("message", JSONObject().put("content", content))))
        assertEquals(LlmProblem.TRUNCATED, assertThrows(LlmFailure::class.java) { LlmAssist.response(envelope("length", "{")) }.problem)
        assertEquals(LlmProblem.REFUSED, assertThrows(LlmFailure::class.java) { LlmAssist.response(envelope("content_filter", "")) }.problem)
        assertEquals(0, LlmAssist.response(envelope("stop", "```json\n{\"accounts\":[]}\n```" )).getJSONArray("accounts").length())
        assertEquals(LlmProblem.RESPONSE, LlmFailure.from(assertThrows(Exception::class.java) { LlmAssist.response(envelope("stop", "not JSON")) }).problem)
    }

    @Test fun localHttpCancellationReleasesCallWithoutWaitingForReadTimeout() = runBlocking {
        val arrived = CompletableDeferred<Unit>(); val release = java.util.concurrent.CountDownLatch(1)
        LanHttpServer(InetAddress.getByName("127.0.0.1"), 0, { it.raw ?: "Transfer error" }) {
            arrived.complete(Unit); release.await(5, java.util.concurrent.TimeUnit.SECONDS); JSONObject()
        }.use { server ->
            try {
                val job = launch { requestLlmBatch(LlmConfig("http://127.0.0.1:${server.port}/v1", "test-key", "custom"), LlmBatch.prepare(accounts(2)), venue) }
                withTimeout(3000) { arrived.await() }
                withTimeout(1500) { job.cancelAndJoin() }
            } finally { release.countDown() }
        }
    }
}

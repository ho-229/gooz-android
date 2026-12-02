package app.gooz.android

import android.app.Application
import android.os.Build
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.analysis.*
import app.gooz.android.data.*
import app.gooz.android.i18n.Strings
import app.gooz.android.i18n.UiText
import app.gooz.android.map.*
import app.gooz.android.map.booths.MapMatching
import app.gooz.android.transfer.*
import app.gooz.android.ui.FollowingState
import app.gooz.android.ui.FollowingViewModel
import java.io.File
import java.net.InetAddress
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AiBatchIntegrationTest {
    @Test fun datedUnnumberedAnnouncementActuallyAppearsAfterReload(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as Application
        if (Build.VERSION.SDK_INT >= 37) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.ACCESS_LOCAL_NETWORK")
        val maps = MapPackageStore(app); val previousMap = maps.selected() ?: maps.maps().first()
        maps.select(maps.maps().first { it.manifest.event == "C109" })
        val store = LlmStore(app); val oldConfig = store.config()
        val directory = File(app.cacheDir, "ai-result-test-${System.nanoTime()}").apply { mkdirs() }
        val post = ProfilePost("991234567890123456", "冬コミ当選しました！火曜日 西あ31ab に配置されました。", Instant.parse("2026-11-09T04:00:00Z"))
        val artist = Account(Platform.X, "999123456789", "ai_test_artist", "(火)西あ31ab", "", Instant.EPOCH, Instant.EPOCH, setOf("api"), pinnedPosts = listOf(post))
        val repository = AccountRepository(directory).apply { save(listOf(artist)) }
        val model = withContext(Dispatchers.Main) { FollowingViewModel(app, SavedStateHandle(), repository) }
        LanHttpServer(InetAddress.getByName("127.0.0.1"), 0, { it.raw ?: "Transfer error" }) { request ->
            val messages = JSONObject(request.body.toString(Charsets.UTF_8)).getJSONArray("messages")
            val input = JSONObject(messages.getJSONObject(1).getString("content"))
            assertEquals("2026-08-16", input.getJSONObject("calendar").getString("previousEditionEnd"))
            assertEquals(post.createdAt.toString(), input.getJSONArray("accounts").getJSONObject(0).getJSONObject("postDates").getString("pinned:991234567890123456"))
            val place = JSONObject().put("edition", "C109").put("day", 1).put("booth", "西あ31ab").put("source", "pinned:991234567890123456").put("quote", post.text)
                .put("editionEvidence", JSONObject().put("source", "pinned:991234567890123456").put("quote", post.text))
            val result = JSONObject().put("accounts", JSONArray().put(JSONObject().put("id", "a0").put("locations", JSONArray().put(place))))
            JSONObject().put("choices", JSONArray().put(JSONObject().put("finish_reason", "stop").put("message", JSONObject().put("content", result.toString()))))
                .put("usage", JSONObject().put("prompt_tokens", 1000).put("completion_tokens", 120))
        }.use { server ->
            val config = LlmConfig("http://127.0.0.1:${server.port}/v1", "test-only-key", "test-model")
            try {
                withTimeout(15_000) { model.state.first { it.busy == null && (it.ready || it.error != null) } }
                assertTrue(model.state.value.error.toString(), model.state.value.ready)
                assertTrue(model.state.value.allProfiles.single().clues.any { it.editionUnspecified })
                store.save(config)
                withContext(Dispatchers.Main) { model.runLlm(config, true) }
                val done = withTimeout(15_000) { model.state.first { it.llmReport?.status != null && it.llmReport?.status != AiRunStatus.RUNNING && it.llmProgress == null && it.busy == null } }
                assertEquals(done.llmReport.toString(), AiRunStatus.FINISHED, done.llmReport?.status)
                assertEquals(AiOutcome.ADDED, done.llmReport!!.rows.single().outcome)
                assertEquals(1, done.llmReport.responses)
                assertEquals(1000L, done.llmReport.inputTokens)
                val venue = VenueMap.load { maps.read(requireNotNull(maps.selected()), it) }
                assertEquals("西あ-31", MapMatching.clues(done.allProfiles, venue).single().tableId)
                assertEquals(ClueContext.DECLARED, done.allProfiles.single().clues.single().context)
                assertEquals(listOf(artist), repository.load())
                val profile = AccountProfile(artist, emptyList(), "")
                val previousEdition = maps.maps().first { it.manifest.event == "C108" }
                val c108 = VenueMap.load { maps.read(previousEdition, it) }
                store.put(profile, config, c108, JSONObject().put("locations", JSONArray()))
                assertNotNull(store.cached(profile, config, c108))
                assertNotNull("Processing C108 must retain the C109 result", store.cached(profile, config, venue))
                assertEquals("西あ-31", MapMatching.clues(store.enrich(listOf(profile)), venue).single().tableId)
            } finally {
                withContext(Dispatchers.Main) { model.viewModelScope.cancel() }
                File(app.filesDir, "llm-results/${LlmAssist.fingerprint(artist, config)}.json").delete()
                if (oldConfig.configured) store.save(oldConfig) else app.getSharedPreferences("llm-assist", 0).edit().clear().commit()
                maps.select(previousMap); directory.deleteRecursively()
            }
        }
    }
    @Test fun authFailureSurvivesRefreshAndSuccessfulBatchIsCached(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as Application
        if (Build.VERSION.SDK_INT >= 37) instrumentation.uiAutomation.grantRuntimePermission(app.packageName, "android.permission.ACCESS_LOCAL_NETWORK")
        val maps = MapPackageStore(app)
        val previousMap = maps.selected() ?: maps.maps().first()
        maps.select(maps.maps().first { it.manifest.event == "C109" })
        val marker = System.nanoTime().toString()
        val directory = File(app.cacheDir, "ai-batch-test-$marker").apply { mkdirs() }
        val accounts = (1..4).map { i -> Account(Platform.X, "$i", "test$i", "C109 AI test $marker $i", "", Instant.EPOCH, Instant.EPOCH, setOf("api")) }
        val repository = AccountRepository(directory).apply { save(accounts) }
        val model = withContext(Dispatchers.Main) { FollowingViewModel(app, SavedStateHandle(), repository) }
        val deny = AtomicBoolean(true); val truncate = AtomicBoolean(false); val requests = AtomicInteger()
        suspend fun awaitState(stage: String, predicate: (FollowingState) -> Boolean): FollowingState = try {
            withTimeout(15_000) { model.state.first(predicate) }
        } catch (error: TimeoutCancellationException) {
            val state = model.state.value
            throw AssertionError("$stage: requests=${requests.get()}, ready=${state.ready}, busy=${state.busy?.id}, progress=${state.llmProgress?.id}, error=${state.error?.let { Strings(app).resolve(it) }}, message=${state.message?.id}, event=${state.llmReport?.event}, pending=${state.llmReport?.total}", error)
        }
        LanHttpServer(InetAddress.getByName("127.0.0.1"), 0, { it.raw ?: "Transfer error" }) { request ->
            requests.incrementAndGet()
            if (deny.get()) throw LanHttpError(401, UiText("Invalid key"))
            if (truncate.get()) return@LanHttpServer JSONObject().put("choices", JSONArray().put(JSONObject().put("finish_reason", "length")
                .put("message", JSONObject().put("content", JSONObject.NULL).put("reasoning_content", "test reasoning"))))
                .put("usage", JSONObject().put("prompt_tokens", 1000).put("completion_tokens", 16_384)
                    .put("completion_tokens_details", JSONObject().put("reasoning_tokens", 16_384)))
            val json = JSONObject(request.body.toString(Charsets.UTF_8))
            val input = JSONObject(json.getJSONArray("messages").getJSONObject(1).getString("content")).getJSONArray("accounts")
            assertEquals(4, input.length())
            val rows = JSONArray((0 until input.length()).map { JSONObject().put("id", input.getJSONObject(it).getString("id")).put("locations", JSONArray()) })
            JSONObject().put("choices", JSONArray().put(JSONObject().put("finish_reason", "stop").put("message", JSONObject().put("content", JSONObject().put("accounts", rows).toString()))))
        }.use { server ->
            val config = LlmConfig("http://127.0.0.1:${server.port}/v1", "test-only-key", "test-model")
            try {
                awaitState("load") { it.ready && it.busy == null }
                withContext(Dispatchers.Main) { model.runLlm(config) }
                val failure = awaitState("auth") { it.llmProgress == null && it.busy == null && it.error != null }
                assertEquals(R.string.ai_incomplete, failure.error!!.id)
                assertTrue(Strings(app).resolve(failure.error).contains("401"))
                assertEquals(1, requests.get())
                assertEquals(AiRunStatus.FAILED, failure.llmReport!!.status)
                assertEquals(0, failure.llmReport.responses)
                assertEquals(1, failure.llmReport.requests)
                deny.set(false)
                truncate.set(true)
                withContext(Dispatchers.Main) { model.runLlm(config) }
                val truncated = awaitState("truncated") { it.llmProgress == null && it.busy == null && it.error != null }
                assertEquals(2, requests.get())
                val report = truncated.llmReport!!
                assertEquals(AiRunStatus.FAILED, report.status)
                assertEquals(1, report.requests)
                assertEquals(1, report.responses)
                assertEquals(1, report.truncatedResponses)
                assertEquals(16_384L, report.reasoningTokens)
                assertEquals(0, report.completed)
                assertEquals(4, report.remaining)
                assertTrue(report.rows.isEmpty())
                assertEquals(LlmProblem.TRUNCATED.name, report.problem)
                assertEquals(report, LlmStore(app).report())
                assertTrue(accounts.all { !File(app.filesDir, "llm-results/${LlmAssist.fingerprint(it, config)}.json").exists() })
                truncate.set(false)
                withContext(Dispatchers.Main) { model.runLlm(config) }
                awaitState("success") { it.llmProgress == null && it.busy == null && it.message?.id == R.string.ai_report_ready }
                assertEquals(3, requests.get())
                assertEquals(4, model.state.value.llmReport!!.rows.count { it.outcome == AiOutcome.NO_MATCH })
                assertEquals(1, model.state.value.llmReport!!.responses)
                val receipt = LlmStore(app).report()!!
                assertEquals(4, receipt.completed)
                assertEquals(AiRunStatus.FINISHED, receipt.status)
                withContext(Dispatchers.Main) { model.dismissMessage() }
                assertNotNull(model.state.value.llmReport)
                withContext(Dispatchers.Main) { model.runLlm(config) }
                awaitState("cached") { it.llmProgress == null && it.busy == null && it.message?.id == R.string.ai_nothing_pending }
                assertEquals(3, requests.get())
                assertEquals(accounts, repository.load())
                assertEquals(0, model.state.value.llmReport!!.requests)
                assertEquals(4, model.state.value.llmReport!!.cached)
                withContext(Dispatchers.Main) { model.runLlm(config, force = true) }
                awaitState("forced") { it.llmProgress == null && it.busy == null && it.message?.id == R.string.ai_report_ready }
                assertEquals(4, requests.get())
            } finally {
                withContext(Dispatchers.Main) { model.viewModelScope.cancel() }
                maps.select(previousMap)
                accounts.forEach { File(app.filesDir, "llm-results/${LlmAssist.fingerprint(it, config)}.json").delete() }
                directory.deleteRecursively()
            }
        }
    }
}

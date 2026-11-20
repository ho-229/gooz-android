package app.gooz.android

import app.gooz.android.analysis.*
import app.gooz.android.data.*
import app.gooz.android.map.*
import app.gooz.android.network.*
import app.gooz.android.transfer.*
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import kotlinx.coroutines.runBlocking

class LlmAssistTest {
    private val venue = fixtureVenue("c109")
    private val artist = account().copy(displayName = "C109 1日目 西あ31ab", bio = "", pinnedPosts = emptyList())
    private fun result(quote: String = artist.displayName!!, booth: String = "西あ31ab", day: Int = 1, edition: Any = "C109") = JSONObject().put("locations", JSONArray().put(
        JSONObject().put("edition", edition).put("day", day).put("booth", booth).put("source", "name").put("quote", quote)))
    @Test fun validatesSourceBoothCalendarAndExplicitEdition() {
        val clue = LlmAssist.validate(result(), artist, venue).single()
        assertEquals("C109", clue.event); assertEquals(1, clue.day); assertFalse(clue.confirmed)
        assertTrue(LlmAssist.validate(result(booth = "西あ32ab"), artist, venue).isEmpty())
        assertTrue(LlmAssist.validate(result(quote = "invented"), artist, venue).isEmpty())
        assertTrue(LlmAssist.validate(result(day = 3), artist, venue).isEmpty())
        assertTrue(LlmAssist.validate(result(edition = "C108"), artist, venue).isEmpty())
        assertTrue(LlmAssist.validate(result(edition = "CXXX"), artist, venue).isEmpty())
        val unknown = artist.copy(displayName = "1日目 西あ31ab")
        assertTrue(LlmAssist.validate(result(quote = unknown.displayName!!), unknown, venue).isEmpty())
        assertTrue(LlmAssist.validate(result(quote = unknown.displayName!!, edition = JSONObject.NULL), unknown, venue).single().editionUnspecified)
    }
    @Test fun aiCanResolveUncertainRulesButNeverOverrideExplicitNegativeOrManualClues() {
        val clue = LlmAssist.validate(result(), artist, venue).single()
        val uncertain = AccountProfile(artist, listOf(clue.copy(context = ClueContext.UNCERTAIN)), "")
        val resolved = LlmAssist.merge(uncertain, venue, result())
        assertEquals(ClueContext.DECLARED, resolved.clues.single().context)
        assertEquals(1, MapMatching.clues(listOf(resolved), venue).size)
        for (protected in listOf(clue.copy(context = ClueContext.NEGATIVE), clue.copy(manual = true), clue.copy(context = ClueContext.HISTORICAL))) {
            val profile = AccountProfile(artist, listOf(protected), "")
            assertEquals(listOf(protected), LlmAssist.merge(profile, venue, result()).clues)
        }
        assertEquals(listOf(clue), LlmAssist.merge(AccountProfile(artist, listOf(clue), ""), venue, result()).clues)
    }
    @Test fun missingConfigurationCannotSendAndEndpointCannotRedirectCredentialsToCleartextPublicHost() {
        assertFalse(LlmConfig().configured)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { requestLlmBatch(LlmConfig(), LlmBatch.prepare(listOf(artist)), venue) } }
        val config = LlmConfig("https://api.example.test/v1/", "test-key", "model")
        assertEquals("https://api.example.test/v1/chat/completions", config.endpoint())
        listOf("http://api.example.test/v1", "https://user:pass@example.test/v1", "https://example.test/v1?key=secret").forEach {
            assertThrows(IllegalArgumentException::class.java) { config.copy(baseUrl = it).endpoint() }
        }
    }
    @Test fun openAiCompatibleRequestUsesConfiguredModelAndRetainsEvidence() {
        var requests = 0
        LanHttpServer(InetAddress.getByName("127.0.0.1"), 0, { it.raw ?: "Transfer error" }) { request ->
            requests++
            assertEquals("/v1/chat/completions", request.path); assertEquals("Bearer test-key", request.headers["authorization"])
            val body = JSONObject(request.body.toString(Charsets.UTF_8)); assertEquals("custom-model", body.getString("model"))
            assertTrue(body.getJSONArray("messages").getJSONObject(1).getString("content").contains("C109"))
            val inputs = JSONObject(body.getJSONArray("messages").getJSONObject(1).getString("content")).getJSONArray("accounts")
            assertEquals(2, inputs.length())
            assertEquals(16384, body.getInt("max_tokens"))
            val results = JSONObject().put("accounts", JSONArray().put(result().put("id", "a1")).put(result().put("id", "a0")))
            JSONObject().put("choices", JSONArray().put(JSONObject().put("finish_reason", "stop").put("message", JSONObject().put("content", results.toString()))))
        }.use { server ->
            val config = LlmConfig("http://127.0.0.1:${server.port}/v1", "test-key", "custom-model")
            val inputs = LlmBatch.prepare(listOf(artist, artist.copy(platformUserId = "another")))
            val response = runBlocking { requestLlmBatch(config, inputs, venue) }
            assertEquals(2, LlmBatch.results(response, inputs, venue).size)
            assertEquals(1, requests)
        }
        assertNotEquals(LlmAssist.fingerprint(artist, LlmConfig()), LlmAssist.fingerprint(artist.copy(bio = "changed"), LlmConfig()))
    }
}

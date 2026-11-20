package app.gooz.android

import app.gooz.android.analysis.*
import org.junit.Assert.*
import org.junit.Test

class AiProvidersTest {
    @Test fun providerSuggestionsHaveValidChatEndpointsAndRemainEditable() {
        AiProviders.all.forEach { provider ->
            provider.endpoints.forEach { endpoint ->
                val config = provider.apply(LlmConfig(), endpoint)
                assertFalse(config.configured)
                assertEquals("${endpoint.url}/chat/completions", config.copy(apiKey = "test-key").endpoint())
                assertEquals(provider.models.first(), config.model)
                assertEquals(provider, AiProviders.matching(endpoint.url + "/"))
                assertTrue(config.copy(apiKey = "test-key", model = "custom-model").configured)
            }
        }
    }
    @Test fun changingServicesOrRegionsDoesNotCarryOverApiKeys() {
        val deepseek = AiProviders.all.first { it.id == "deepseek" }
        val config = deepseek.apply(LlmConfig()).copy(apiKey = "private-test-key")
        assertEquals(config.apiKey, deepseek.apply(config).apiKey)
        val qwen = AiProviders.all.first { it.id == "qwen" }
        assertEquals("", qwen.apply(config).apiKey)
        val beijing = qwen.apply(config).copy(apiKey = "beijing-only")
        assertEquals("", qwen.apply(beijing, qwen.endpoints.last()).apiKey)
    }
}

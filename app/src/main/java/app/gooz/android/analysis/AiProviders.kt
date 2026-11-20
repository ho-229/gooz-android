package app.gooz.android.analysis

import java.net.URI

internal data class AiEndpoint(val region: String, val url: String)
internal data class AiProvider(val id: String, val name: String, val endpoints: List<AiEndpoint>, val models: List<String>, val documentation: String) {
    fun apply(config: LlmConfig, endpoint: AiEndpoint = endpoints.first()): LlmConfig = config.copy(
        baseUrl = endpoint.url,
        apiKey = if (origin(config.baseUrl) == origin(endpoint.url)) config.apiKey else "",
        model = if (config.model in models) config.model else models.first(),
    )
    companion object {
        private fun origin(url: String): String? = runCatching { URI(url).let { "${it.scheme}://${it.host}:${it.port}" } }.getOrNull()
    }
}

/** Convenience suggestions verified against the linked official docs on 2026-11-17. All fields remain editable. */
internal object AiProviders {
    val all = listOf(
        AiProvider("openai", "OpenAI", listOf(AiEndpoint("", "https://api.openai.com/v1")),
            listOf("gpt-6-luna", "gpt-6.1-sol", "gpt-5.4-mini"), "https://developers.openai.com/api/docs/models"),
        AiProvider("deepseek", "DeepSeek", listOf(AiEndpoint("", "https://api.deepseek.com")),
            listOf("deepseek-flash", "deepseek-v4-pro"), "https://api-docs.deepseek.com/"),
        AiProvider("gemini", "Gemini", listOf(AiEndpoint("", "https://generativelanguage.googleapis.com/v1beta/openai")),
            listOf("gemini-3.6-flash", "gemini-4-hydrogen", "gemini-3.5-flash-lite"), "https://aistudio.google.com/docs/openai"),
        AiProvider("qwen", "Qwen", listOf(AiEndpoint("beijing", "https://dashscope.aliyuncs.com/compatible-mode/v1"),
            AiEndpoint("singapore", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1")),
            listOf("qwen3.8-flash", "qwen3.7-plus", "qwen4-max"), "https://help.aliyun.com/zh/model-studio/compatibility-of-openai-with-dashscope"),
        AiProvider("kimi", "Kimi", listOf(AiEndpoint("", "https://api.moonshot.cn/v1")),
            listOf("kimi-k3.1-pro"), "https://platform.kimi.com/docs/get-api-key"),
    )
    fun matching(url: String): AiProvider? = all.firstOrNull { provider -> provider.endpoints.any { it.url == url.trim().trimEnd('/') } }
}

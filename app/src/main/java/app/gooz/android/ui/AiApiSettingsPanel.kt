package app.gooz.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.analysis.*
import app.gooz.android.i18n.rememberStrings

@Composable internal fun AiApiSettingsPanel(saved: LlmConfig, running: Boolean, onSave: (LlmConfig) -> Unit) {
    val strings = rememberStrings()
    val uri = LocalUriHandler.current
    var config by remember(saved) { mutableStateOf(saved) }
    var providerId by remember(saved) { mutableStateOf(AiProviders.matching(saved.baseUrl)?.id) }
    val provider = AiProviders.all.find { it.id == providerId }
    Text(strings[R.string.ai_provider], style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AiProviders.all.forEach { option ->
            FilterChip(providerId == option.id, { providerId = option.id; config = option.apply(config) }, enabled = !running,
                label = { Text(option.name) }, shape = MaterialTheme.shapes.medium, modifier = Modifier.testTag("ai-provider-${option.id}"))
        }
        FilterChip(providerId == null, { providerId = null }, enabled = !running, label = { Text(strings[R.string.ai_custom]) }, shape = MaterialTheme.shapes.medium)
    }
    Text(strings[R.string.ai_config_hint], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (provider != null && provider.endpoints.size > 1) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            provider.endpoints.forEach { endpoint ->
                FilterChip(config.baseUrl == endpoint.url, { config = provider.apply(config, endpoint) }, enabled = !running,
                    label = { Text(strings[if (endpoint.region == "beijing") R.string.ai_region_beijing else R.string.ai_region_singapore]) },
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.testTag("ai-endpoint-${endpoint.region}"))
            }
        }
    }
    OutlinedTextField(config.baseUrl, { config = config.copy(baseUrl = it) }, Modifier.fillMaxWidth().testTag("ai-url"),
        label = { Text(strings[R.string.llm_url]) }, placeholder = { Text("https://api.example.com/v1") },
        singleLine = true, enabled = !running, shape = MaterialTheme.shapes.medium)
    OutlinedTextField(config.model, { config = config.copy(model = it) }, Modifier.fillMaxWidth().testTag("ai-model"),
        label = { Text(strings[R.string.llm_model]) }, singleLine = true, enabled = !running, shape = MaterialTheme.shapes.medium)
    if (provider != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            provider.models.forEach { model ->
                FilterChip(config.model == model, { config = config.copy(model = model) }, enabled = !running,
                    label = { Text(model) }, shape = MaterialTheme.shapes.medium, modifier = Modifier.testTag("ai-model-$model"))
            }
        }
    }
    OutlinedTextField(config.apiKey, { config = config.copy(apiKey = it) }, Modifier.fillMaxWidth().testTag("ai-key"),
        label = { Text("API Key") }, singleLine = true, enabled = !running,
        visualTransformation = PasswordVisualTransformation(), shape = MaterialTheme.shapes.medium)
    AppButton({ onSave(config) }, Modifier.fillMaxWidth().testTag("ai-save"), !running && config.configured) { Text(strings[R.string.llm_save]) }
    if (provider != null) AppTextButton({ uri.openUri(provider.documentation) }, Modifier.fillMaxWidth()) { Text(strings[R.string.ai_provider_docs]) }
}

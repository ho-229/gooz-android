package app.gooz.android.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import app.gooz.android.R
import app.gooz.android.analysis.*
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.i18n.UiText

internal data class AiSettings(
    val config: LlmConfig,
    val progress: UiText?,
    val onSave: (LlmConfig, () -> Unit) -> Unit,
    val onRun: (LlmConfig, Boolean) -> Unit,
    val onStop: () -> Unit,
    val report: AiRunReport? = null,
)

@Composable internal fun AiToolsPanel(settings: AiSettings, onApi: () -> Unit, onBooth: () -> Unit) {
    val strings = rememberStrings()
    SettingsGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(strings[R.string.ai_api_title], style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (settings.config.configured) settings.config.model else strings[R.string.ai_not_configured],
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (settings.config.configured) {
                Text(AiProviders.matching(settings.config.baseUrl)?.name ?: strings[R.string.ai_custom], style = MaterialTheme.typography.labelMedium)
                Text(settings.config.baseUrl, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AppTextButton(onApi, Modifier.testTag("ai-api")) { Text(strings[R.string.ai_edit_api]) }
        }
    }
    Text(strings[R.string.ai_available_tools], Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.labelLarge)
    SettingsGroup {
        SettingsAction(strings[R.string.ai_booth_title], strings[R.string.ai_booth_summary], AppIcon.MapPin, true, onBooth, "ai-booth")
    }
}

@Composable internal fun AiBoothToolPanel(settings: AiSettings) {
    val strings = rememberStrings()
    Text(strings[R.string.llm_description], style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (settings.progress != null) {
        Text(strings.resolve(settings.progress), style = MaterialTheme.typography.bodyMedium)
        AppButton(settings.onStop, Modifier.fillMaxWidth().testTag("ai-stop")) { Text(strings[R.string.llm_stop]) }
    } else AppButton({ settings.onRun(settings.config, false) }, Modifier.fillMaxWidth().testTag("ai-run"), settings.config.configured) {
        Text(strings[R.string.llm_run])
    }
    if (settings.progress == null && settings.report != null) AppTextButton({ settings.onRun(settings.config, true) },
        Modifier.testTag("ai-rerun"), settings.config.configured) { Text(strings[R.string.ai_rerun]) }
    if (!settings.config.configured) Text(strings[R.string.ai_configure_first], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    settings.report?.let { AiRunReportPanel(it) }
}

package app.gooz.android.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.i18n.rememberStrings

/** The system owns launch branding; this surface only provides map-load recovery. */
@Composable
internal fun LaunchSurface(failed: Boolean = false, onRetry: () -> Unit = {}, onSettings: () -> Unit = {}) {
    val strings = rememberStrings()
    Surface(Modifier.fillMaxSize().testTag("app-launch"), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding().padding(32.dp), contentAlignment = Alignment.Center) {
            if (failed) Column(Modifier.widthIn(max = 320.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AppIcon(AppIcon.Map, modifier = Modifier.size(32.dp))
                Text(strings[R.string.launch_error],
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AppButton(onRetry, Modifier.fillMaxWidth().testTag("launch-retry")) { Text(strings[R.string.text_retry]) }
                    AppTextButton(onSettings, Modifier.testTag("launch-settings")) { Text(strings[R.string.launch_manage_maps]) }
            }
        }
    }
}

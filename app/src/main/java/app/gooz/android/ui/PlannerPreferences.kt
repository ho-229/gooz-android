package app.gooz.android.ui

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import app.gooz.android.data.plannerPreferences

internal val LocalPlannerPreferences = staticCompositionLocalOf<SharedPreferences?> { null }

@Composable
internal fun rememberPlannerPreferences(): SharedPreferences {
    val context = LocalContext.current
    return LocalPlannerPreferences.current ?: remember(context) { context.plannerPreferences() }
}

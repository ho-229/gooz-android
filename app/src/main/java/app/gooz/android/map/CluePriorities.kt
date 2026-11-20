package app.gooz.android.map

import app.gooz.android.data.VisitPriority

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.gooz.android.data.dataJson

/** Personal labels can exist before a booth has been added to an itinerary. */
@Composable
internal fun rememberCluePriorities(event: String, day: Int): MutableState<Map<String, VisitPriority>> {
    val context = LocalContext.current
    val preferences = LocalTourPreferences.current ?: remember(context) { context.getSharedPreferences("tour-plans-v1", 0) }
    val key = "$event-$day-clue-priorities"
    val state = remember(key) { mutableStateOf(runCatching {
        dataJson.decodeFromString<Map<String, VisitPriority>>(preferences.getString(key, "{}").orEmpty())
    }.getOrDefault(emptyMap())) }
    LaunchedEffect(key, state.value) {
        preferences.edit().putString(key, dataJson.encodeToString(state.value)).apply()
    }
    return state
}

package app.gooz.android.map.booths

import androidx.compose.runtime.*
import app.gooz.android.data.VisitPriority
import app.gooz.android.data.dataJson
import app.gooz.android.ui.rememberPlannerPreferences

/** Personal labels can exist before a booth has been added to an itinerary. */
@Composable
internal fun rememberCluePriorities(event: String, day: Int): MutableState<Map<String, VisitPriority>> {
    val preferences = rememberPlannerPreferences()
    val key = "$event-$day-clue-priorities"
    val state = remember(key) { mutableStateOf(runCatching {
        dataJson.decodeFromString<Map<String, VisitPriority>>(preferences.getString(key, "{}").orEmpty())
    }.getOrDefault(emptyMap())) }
    LaunchedEffect(key, state.value) {
        preferences.edit().putString(key, dataJson.encodeToString(state.value)).apply()
    }
    return state
}

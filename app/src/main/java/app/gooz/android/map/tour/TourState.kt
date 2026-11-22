package app.gooz.android.map.tour

import androidx.compose.runtime.*
import app.gooz.android.data.TourHistory
import app.gooz.android.data.TourPlan
import app.gooz.android.ui.rememberPlannerPreferences

/** One persistent itinerary per event/day; account import never replaces manual route edits. */
@Composable
internal fun rememberTourState(event: String, day: Int): MutableState<TourPlan> {
    val preferences = rememberPlannerPreferences()
    val key = "$event-$day"
    val state = remember(key) { mutableStateOf(TourPlan.decode(preferences.getString(key, "").orEmpty())) }
    LaunchedEffect(key, state.value) { preferences.edit().putString(key, state.value.encode()).apply() }
    return state
}

@Composable
internal fun rememberTourHistory(event: String, day: Int): MutableState<TourHistory> {
    val preferences = rememberPlannerPreferences()
    val key = "$event-$day-history"
    val state = remember(key) { mutableStateOf(TourHistory.decode(preferences.getString(key, "").orEmpty())) }
    LaunchedEffect(key, state.value) { preferences.edit().putString(key, state.value.encode()).apply() }
    return state
}
